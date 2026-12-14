package pro.cslauncher.hostagent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;

/**
 * CS Launcher X host agent ({@code -javaagent:cs-host-agent.jar}).
 *
 * <p><b>Player limit.</b> The integrated server's player list passes a fixed 8 as the maximum to its parent
 * constructor ({@code super(server, registries, storage, 8)}). The class is found by shape rather than by name, so it
 * works on obfuscated and unobfuscated versions alike: it overrides the login check that takes a
 * {@code java.net.SocketAddress}, and its constructor pushes 8 right before calling the four-argument parent
 * constructor that ends in an {@code int}. That constant becomes
 * {@code Integer.getInteger("cs.host.maxPlayers", 8).intValue()}.
 *
 * <p>26.x passes no limit to the player list any more: {@code IntegratedServer.getMaxPlayers()} returns a constant 8
 * ({@code bipush 8; ireturn}). That constant gets the same replacement (the class is unobfuscated there).
 *
 * <p><b>Publish lines (26.x).</b> 26.x no longer logs a line when a world is opened to LAN from the Multiplayer
 * Options screen, and logs nothing when it is closed again. In the integrated server (the class with an
 * {@code int publishedPort} field) the agent prints {@code [cs-host] published=<result> port=<publishedPort>} when
 * {@code publishServer} returns, and {@code [cs-host] Stopping server publish} when the world is unpublished, so the
 * launcher's e4mc publisher follows both.
 *
 * <p>Every inserted sequence is straight-line code without branches, so the existing stack map frames stay valid;
 * the class writer only recomputes the maximum stack size and locals.
 */
public final class HostAgent {
    public static final String PROPERTY = "cs.host.maxPlayers";
    public static final String PUBLISH_LINE = "[cs-host] published=";
    public static final String UNPUBLISH_LINE = "[cs-host] Stopping server publish";

    private static final byte[] LOGIN_NEEDLE = "java/net/SocketAddress".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PUBLISH_NEEDLE = "publishedPort".getBytes(StandardCharsets.US_ASCII);

    private HostAgent() {}

    public static void premain(String args, Instrumentation inst) {
        inst.addTransformer(new Transformer(), false);
        System.out.println("[cs-host-agent] active, player limit " + Integer.getInteger(PROPERTY, 8));
    }

    public static void agentmain(String args, Instrumentation inst) { premain(args, inst); }

    static final class Transformer implements ClassFileTransformer {
        private volatile boolean limitDone, publishDone;

        @Override
        public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain pd, byte[] bytes) {
            if (bytes == null || name == null) return null;
            // Minecraft 1.21.11 added BufferBuilder.lineWidth. On 32-bit Android its first
            // HUD initialization can write through an uninitialised native vertex pointer and crash
            // inside Unsafe.putFloat. Preserve the required attribute but use a bit-equivalent integer store on this ABI.
            if ("net/minecraft/class_287".equals(name) && isArm32Android()) {
                try {
                    byte[] fixed = patchArm32BufferBuilderLineWidth(bytes);
                    if (fixed != null) System.out.println("[cs-host-agent] ARM32 1.21.11 BufferBuilder line-width compatibility fix installed");
                    return fixed;
                } catch (Throwable t) {
                    System.out.println("[cs-host-agent] ARM32 BufferBuilder compatibility patch skipped: " + t);
                    return null;
                }
            }
            // This exact mod class is handled independently of the LAN hooks, which may already have finished.
            if ("net/vulkanmod/vulkan/Renderer".equals(name)) {
                try {
                    byte[] fixed = patchVulkanSync(bytes);
                    if (fixed != null) System.out.println("[cs-host-agent] VulkanMod swapchain semaphore cleanup fix installed");
                    else System.out.println("[cs-host-agent] VulkanMod cleanup pattern not found; left unchanged");
                    return fixed;
                } catch (Throwable t) {
                    System.out.println("[cs-host-agent] VulkanMod cleanup left unchanged: " + t);
                    return null;
                }
            }
            // Fabric's transformed OptionsScreen contains the VulkanMod screen reference. Handle it even
            // after the unrelated LAN hooks have finished, and never touch other Minecraft versions blindly.
            if ("net/minecraft/client/gui/screens/options/OptionsScreen".equals(name)
                    && contains(bytes, "net/vulkanmod/config/gui/VOptionScreen".getBytes(StandardCharsets.US_ASCII))) {
                try {
                    byte[] fixed = patchOptionsScreenFallback(bytes);
                    if (fixed != null) System.out.println("[cs-host-agent] vanilla video-settings fallback installed");
                    else System.out.println("[cs-host-agent] video-settings layout not recognised; fallback skipped");
                    return fixed;
                } catch (Throwable t) {
                    System.out.println("[cs-host-agent] video-settings fallback left unchanged: " + t);
                    return null;
                }
            }
            if (limitDone && publishDone) return null;
            if (name.startsWith("java/") || name.startsWith("javax/") || name.startsWith("sun/") || name.startsWith("jdk/")
                    || name.startsWith("com/sun/") || name.startsWith("pro/cslauncher/")) return null;
            try {
                if (!publishDone && contains(bytes, PUBLISH_NEEDLE)) {
                    Patched r = patchIntegratedServer(bytes);
                    if (r != null) {
                        publishDone = true;
                        if (r.limit) limitDone = true;
                        System.out.println("[cs-host-agent] publish hook" + (r.limit ? " + player limit hook" : "") + " installed in " + name);
                        return r.bytes;
                    }
                }
                if (!limitDone && contains(bytes, LOGIN_NEEDLE)) {
                    byte[] out = patchPlayerLimit(bytes);
                    if (out != null) { limitDone = true; System.out.println("[cs-host-agent] player limit hook installed in " + name); return out; }
                }
            } catch (Throwable t) {
                // Never break class loading: the game simply keeps its own behaviour.
                System.out.println("[cs-host-agent] left " + name + " unchanged: " + t);
            }
            return null;
        }
    }

    /**
     * VulkanMod 0.6.8 recreates the swapchain before destroying old semaphores. Its cleanup loop must use the
     * old semaphore list's size, not the newly-created swapchain's image count (which may grow OR shrink).
     * Match only the exact method/field/call shape and preserve the original stack frames; otherwise do nothing.
     */
    static byte[] patchVulkanSync(byte[] bytes) {
        ClassNode cn = read(bytes);
        if (!"net/vulkanmod/vulkan/Renderer".equals(cn.name)) return null;
        boolean hasList = false;
        for (FieldNode f : cn.fields) {
            if ("renderFinishedSemaphores".equals(f.name) && "Ljava/util/ArrayList;".equals(f.desc)
                    && (f.access & Opcodes.ACC_STATIC) == 0) hasList = true;
        }
        if (!hasList) return null;
        MethodNode target = null;
        FieldInsnNode field = null;
        MethodInsnNode call = null;
        int matches = 0;
        for (MethodNode m : cn.methods) {
            if (!"destroySyncObjects".equals(m.name) || !"()V".equals(m.desc) || (m.access & Opcodes.ACC_STATIC) != 0) continue;
            for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
                if (!(i instanceof FieldInsnNode) || i.getOpcode() != Opcodes.GETFIELD) continue;
                FieldInsnNode f = (FieldInsnNode) i;
                if (!cn.name.equals(f.owner) || !"swapChain".equals(f.name)
                        || !"Lnet/vulkanmod/vulkan/framebuffer/SwapChain;".equals(f.desc)) continue;
                AbstractInsnNode n = nextReal(i);
                if (!(n instanceof MethodInsnNode) || n.getOpcode() != Opcodes.INVOKEVIRTUAL) continue;
                MethodInsnNode c = (MethodInsnNode) n;
                if (!"net/vulkanmod/vulkan/framebuffer/SwapChain".equals(c.owner) || !"getImagesNum".equals(c.name) || !"()I".equals(c.desc)) continue;
                target = m; field = f; call = c; matches++;
            }
        }
        if (matches != 1) return null;
        target.instructions.set(field, new FieldInsnNode(Opcodes.GETFIELD, cn.name, "renderFinishedSemaphores", "Ljava/util/ArrayList;"));
        target.instructions.set(call, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/util/ArrayList", "size", "()I", false));
        return write(cn);
    }

    /**
     * 1.21.11's BufferBuilder writes the LineWidth vertex attribute through
     * MemoryUtil.memPutFloat. On ARM32 Android, the Unsafe.putFloat path faults.
     * Keep the original beginElement call (it advances the vertex format mask and
     * obtains the correct address), but store the identical IEEE-754 bits through
     * MemoryUtil.memPutInt instead. This preserves the required LineWidth element
     * and avoids the unsupported float-specific Unsafe operation.
     */
    static byte[] patchArm32BufferBuilderLineWidth(byte[] bytes) {
        ClassNode cn = read(bytes);
        if (!"net/minecraft/class_287".equals(cn.name)) return null;
        MethodNode target = null;
        MethodInsnNode floatStore = null;
        int matches = 0;
        for (MethodNode m : cn.methods) {
            if ("method_75298".equals(m.name) && "(F)Lnet/minecraft/class_4588;".equals(m.desc)
                    && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) == 0) {
                if (target != null) return null;
                target = m;
            }
        }
        if (target == null) return null;
        for (AbstractInsnNode i = target.instructions.getFirst(); i != null; i = i.getNext()) {
            if (!(i instanceof MethodInsnNode)) continue;
            MethodInsnNode call = (MethodInsnNode) i;
            if (call.getOpcode() == Opcodes.INVOKESTATIC
                    && "org/lwjgl/system/MemoryUtil".equals(call.owner)
                    && "memPutFloat".equals(call.name) && "(JF)V".equals(call.desc)) {
                floatStore = call;
                matches++;
            }
        }
        // Fail closed if this is not the exact bytecode shape we know how to fix.
        if (matches != 1) return null;

        target.instructions.insertBefore(floatStore, new MethodInsnNode(
                Opcodes.INVOKESTATIC, "java/lang/Float", "floatToRawIntBits", "(F)I", false));
        target.instructions.set(floatStore, new MethodInsnNode(
                Opcodes.INVOKESTATIC, "org/lwjgl/system/MemoryUtil", "memPutInt", "(JI)V", false));
        return write(cn);
    }

    /** Only apply the vertex-width workaround to Android's 32-bit ARM runtime. */
    private static boolean isArm32Android() {
        String arch = System.getProperty("os.arch", "");
        String bits = System.getProperty("sun.arch.data.model", "");
        String vmName = System.getProperty("java.vm.name", "");
        String runtimeName = System.getProperty("java.runtime.name", "");
        String osVersion = System.getProperty("os.version", "");
        // AndroidRuntimeEnv sets os.version to "Android-<release>" for the embedded HotSpot VM.
        // Unlike Dalvik-specific names, this also identifies the OpenJDK Android runtime used by the launcher.
        boolean androidRuntime = vmName.toLowerCase(java.util.Locale.ROOT).contains("dalvik")
                || runtimeName.toLowerCase(java.util.Locale.ROOT).contains("android")
                || osVersion.toLowerCase(java.util.Locale.ROOT).startsWith("android-");
        return ("arm".equalsIgnoreCase(arch) || "armv7l".equalsIgnoreCase(arch))
                && "32".equals(bits) && androidRuntime;
    }

    // ------------------------------------------------------------------ 26.1.2 VulkanMod video-settings fallback

    /** Add a second entry to the existing options grid, without touching the mod's normal button.
     * Match the actual 26.1.2 bytecode shape exactly. Unsupported versions stay unchanged. */
    static byte[] patchOptionsScreenFallback(byte[] bytes) {
        ClassNode cn = read(bytes);
        String self = "net/minecraft/client/gui/screens/options/OptionsScreen";
        String video = "net/minecraft/client/gui/screens/options/VideoSettingsScreen";
        String row = "net/minecraft/client/gui/layouts/GridLayout$RowHelper";
        String screen = "Lnet/minecraft/client/gui/screens/Screen;";
        String options = "Lnet/minecraft/client/Options;";
        String component = "Lnet/minecraft/network/chat/Component;";
        String button = "Lnet/minecraft/client/gui/components/Button;";
        String element = "Lnet/minecraft/client/gui/layouts/LayoutElement;";
        if (!self.equals(cn.name)) return null;
        boolean hasOptions = false, hasConstructor = false, hasOpenButton = false;
        for (FieldNode f : cn.fields) if ("options".equals(f.name) && options.equals(f.desc)) hasOptions = true;
        for (MethodNode m : cn.methods) {
            if ("csVanillaVideoSettings".equals(m.name)) return null;
            if ("openScreenButton".equals(m.name) && ("(" + component + "Ljava/util/function/Supplier;)" + button).equals(m.desc)) hasOpenButton = true;
            for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
                if (i instanceof MethodInsnNode) {
                    MethodInsnNode c = (MethodInsnNode) i;
                    if (c.getOpcode() == Opcodes.INVOKESPECIAL && video.equals(c.owner) && "<init>".equals(c.name)
                            && ("(" + screen + "Lnet/minecraft/client/Minecraft;" + options + ")V").equals(c.desc)) hasConstructor = true;
                }
            }
        }
        if (!hasOptions || !hasConstructor || !hasOpenButton) return null;
        MethodNode init = null;
        AbstractInsnNode insertion = null;
        int rowLocal = -1, matches = 0;
        for (MethodNode m : cn.methods) {
            if (!"init".equals(m.name) || !"()V".equals(m.desc)) continue;
            for (AbstractInsnNode i = m.instructions.getFirst(); i != null; i = i.getNext()) {
                if (!(i instanceof FieldInsnNode) || i.getOpcode() != Opcodes.GETSTATIC) continue;
                FieldInsnNode f = (FieldInsnNode) i;
                if (!self.equals(f.owner) || !"VIDEO".equals(f.name) || !component.equals(f.desc)) continue;
                AbstractInsnNode thisLoad = previousReal(i), rowLoad = previousReal(thisLoad);
                AbstractInsnNode n = nextReal(i);
                if (!(thisLoad instanceof VarInsnNode) || thisLoad.getOpcode() != Opcodes.ALOAD || ((VarInsnNode)thisLoad).var != 0
                        || !(rowLoad instanceof VarInsnNode) || rowLoad.getOpcode() != Opcodes.ALOAD
                        || !(n instanceof VarInsnNode) || n.getOpcode() != Opcodes.ALOAD || ((VarInsnNode)n).var != 0) continue;
                n = nextReal(n);
                if (!(n instanceof InvokeDynamicInsnNode)) continue;
                n = nextReal(n);
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode open = (MethodInsnNode)n;
                if (!self.equals(open.owner) || !"openScreenButton".equals(open.name)
                        || !("(" + component + "Ljava/util/function/Supplier;)" + button).equals(open.desc)) continue;
                n = nextReal(n);
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode add = (MethodInsnNode)n;
                if (!row.equals(add.owner) || !"addChild".equals(add.name) || !("(" + element + ")" + element).equals(add.desc)) continue;
                n = nextReal(n);
                if (n == null || n.getOpcode() != Opcodes.POP) continue;
                init = m; insertion = n; rowLocal = ((VarInsnNode)rowLoad).var; matches++;
            }
        }
        if (matches != 1) return null;

        // A separate supplier constructs the vanilla screen directly, so VulkanMod's injected
        // lambda$init$2 hook cannot redirect the fallback back to its own screen.
        MethodNode helper = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC,
                "csVanillaVideoSettings", "()" + screen, null, null);
        helper.instructions.add(new TypeInsnNode(Opcodes.NEW, video));
        helper.instructions.add(new InsnNode(Opcodes.DUP));
        helper.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        helper.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        helper.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, self, "minecraft", "Lnet/minecraft/client/Minecraft;"));
        helper.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        helper.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, self, "options", options));
        helper.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, video, "<init>",
                "(" + screen + "Lnet/minecraft/client/Minecraft;" + options + ")V", false));
        helper.instructions.add(new InsnNode(Opcodes.ARETURN));
        cn.methods.add(helper);

        InsnList add = new InsnList();
        add.add(new VarInsnNode(Opcodes.ALOAD, rowLocal));
        add.add(new VarInsnNode(Opcodes.ALOAD, 0));
        add.add(new LdcInsnNode("Video Settings (Vanilla)"));
        add.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/network/chat/Component", "literal",
                "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;", true));
        add.add(new VarInsnNode(Opcodes.ALOAD, 0));
        add.add(new InvokeDynamicInsnNode("get", "(L" + self + ";)Ljava/util/function/Supplier;",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false),
                Type.getType("()Ljava/lang/Object;"),
                new Handle(Opcodes.H_INVOKEVIRTUAL, self, "csVanillaVideoSettings", "()" + screen, false),
                Type.getType("()" + screen)));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, self, "openScreenButton",
                "(" + component + "Ljava/util/function/Supplier;)" + button, false));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, row, "addChild", "(" + element + ")" + element, false));
        add.add(new InsnNode(Opcodes.POP));
        init.instructions.insert(insertion, add);
        return write(cn);
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode i) {
        if (i == null) return null;
        i = i.getPrevious();
        while (i != null && i.getOpcode() < 0) i = i.getPrevious();
        return i;
    }

    // ------------------------------------------------------------------ player limit

    /** Patched class bytes, or null when this is not the integrated server's player list. */
    static byte[] patchPlayerLimit(byte[] bytes) {
        ClassNode cn = read(bytes);
        if (cn.superName == null || cn.superName.equals("java/lang/Object")) return null;
        boolean loginCheck = false;
        for (MethodNode m : cn.methods) {
            if ((m.access & Opcodes.ACC_STATIC) == 0 && m.desc.startsWith("(Ljava/net/SocketAddress;L")) { loginCheck = true; break; }
        }
        if (!loginCheck) return null;
        int patched = 0;
        for (MethodNode m : cn.methods) {
            if (!"<init>".equals(m.name)) continue;
            for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn.getOpcode() != Opcodes.BIPUSH || ((IntInsnNode) insn).operand != 8) continue;
                AbstractInsnNode next = nextReal(insn);
                if (!(next instanceof MethodInsnNode) || next.getOpcode() != Opcodes.INVOKESPECIAL) continue;
                MethodInsnNode call = (MethodInsnNode) next;
                if (!"<init>".equals(call.name) || !call.owner.equals(cn.superName) || !call.desc.endsWith("I)V")) continue;
                if (Type.getArgumentTypes(call.desc).length != 4) continue;
                m.instructions.insertBefore(insn, limitFromProperty());
                AbstractInsnNode after = insn.getNext();
                m.instructions.remove(insn);
                insn = after.getPrevious();
                patched++;
            }
        }
        return patched == 0 ? null : write(cn);
    }

    // ------------------------------------------------------------------ publish / unpublish lines

    static final class Patched {
        final byte[] bytes; final boolean limit;
        Patched(byte[] bytes, boolean limit) { this.bytes = bytes; this.limit = limit; }
    }

    /** Publish-hook bytes only (tests). */
    static byte[] patchPublish(byte[] bytes) {
        Patched r = patchIntegratedServer(bytes);
        return r == null ? null : r.bytes;
    }

    /**
     * The integrated server (an int {@code publishedPort} field): publish / unpublish lines, plus the 26.x player
     * limit in {@code getMaxPlayers()}. Null when this is not that class or nothing matched.
     */
    static Patched patchIntegratedServer(byte[] bytes) {
        ClassNode cn = read(bytes);
        boolean portField = false;
        for (FieldNode f : cn.fields) if ("publishedPort".equals(f.name) && "I".equals(f.desc) && (f.access & Opcodes.ACC_STATIC) == 0) portField = true;
        if (!portField) return null;
        int patched = 0;
        boolean limit = false;
        for (MethodNode m : cn.methods) {
            boolean instance = (m.access & Opcodes.ACC_STATIC) == 0 && (m.access & Opcodes.ACC_ABSTRACT) == 0;
            if (!instance) continue;
            if ("getMaxPlayers".equals(m.name) && "()I".equals(m.desc)) {
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() != Opcodes.BIPUSH || ((IntInsnNode) insn).operand != 8) continue;
                    AbstractInsnNode next = nextReal(insn);
                    if (next == null || next.getOpcode() != Opcodes.IRETURN) continue;
                    m.instructions.insertBefore(insn, limitFromProperty());
                    AbstractInsnNode after = insn.getNext();
                    m.instructions.remove(insn);
                    insn = after.getPrevious();
                    limit = true;
                }
            } else if ("publishServer".equals(m.name) && m.desc.endsWith(")Z")) {
                int tmp = m.maxLocals;
                for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() != Opcodes.IRETURN) continue;
                    // stack [Z] → store, print "[cs-host] published=" + Z + " port=" + this.publishedPort, reload
                    InsnList l = new InsnList();
                    l.add(new VarInsnNode(Opcodes.ISTORE, tmp));
                    l.add(new FieldInsnNode(Opcodes.GETSTATIC, "java/lang/System", "out", "Ljava/io/PrintStream;"));
                    l.add(new TypeInsnNode(Opcodes.NEW, "java/lang/StringBuilder"));
                    l.add(new InsnNode(Opcodes.DUP));
                    l.add(new LdcInsnNode(PUBLISH_LINE));
                    l.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false));
                    l.add(new VarInsnNode(Opcodes.ILOAD, tmp));
                    l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Z)Ljava/lang/StringBuilder;", false));
                    l.add(new LdcInsnNode(" port="));
                    l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false));
                    l.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    l.add(new FieldInsnNode(Opcodes.GETFIELD, cn.name, "publishedPort", "I"));
                    l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append", "(I)Ljava/lang/StringBuilder;", false));
                    l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false));
                    l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/io/PrintStream", "println", "(Ljava/lang/String;)V", false));
                    l.add(new VarInsnNode(Opcodes.ILOAD, tmp));
                    m.instructions.insertBefore(insn, l);
                    patched++;
                }
            } else if (("unpublishServer".equals(m.name) || "teardownPublishedState".equals(m.name)) && m.instructions.size() > 0) {
                InsnList l = new InsnList();
                l.add(new FieldInsnNode(Opcodes.GETSTATIC, "java/lang/System", "out", "Ljava/io/PrintStream;"));
                l.add(new LdcInsnNode(UNPUBLISH_LINE));
                l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/io/PrintStream", "println", "(Ljava/lang/String;)V", false));
                m.instructions.insert(l);
                patched++;
            }
        }
        return patched == 0 && !limit ? null : new Patched(write(cn), limit);
    }

    // ------------------------------------------------------------------ helpers

    /** {@code Integer.getInteger("cs.host.maxPlayers", 8).intValue()} — leaves one int on the stack. */
    private static InsnList limitFromProperty() {
        InsnList repl = new InsnList();
        repl.add(new LdcInsnNode(PROPERTY));
        repl.add(new IntInsnNode(Opcodes.BIPUSH, 8));
        repl.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Integer", "getInteger", "(Ljava/lang/String;I)Ljava/lang/Integer;", false));
        repl.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Integer", "intValue", "()I", false));
        return repl;
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, 0);
        return cn;
    }

    private static byte[] write(ClassNode cn) {
        // Frames are kept from the original (nothing branches in what was inserted); only max stack/locals change.
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(w);
        return w.toByteArray();
    }

    /** The next instruction that is not a label, line number or frame. */
    static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        AbstractInsnNode n = insn.getNext();
        while (n != null && n.getOpcode() < 0) n = n.getNext();
        return n;
    }

    static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0, end = hay.length - needle.length; i <= end; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }
}
