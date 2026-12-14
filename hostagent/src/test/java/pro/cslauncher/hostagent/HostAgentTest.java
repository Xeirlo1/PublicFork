package pro.cslauncher.hostagent;

import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Builds stand-ins for the game classes the agent targets (same shapes as Minecraft's), patches them and runs the
 * patched bytecode on the JVM, which verifies it (stack map frames included) when the class is defined.
 */
public class HostAgentTest implements Opcodes {

    /** Loads generated classes by name; the JVM verifies each one at definition. */
    static final class Loader extends ClassLoader {
        final Map<String, byte[]> classes = new HashMap<>();
        Loader() { super(HostAgentTest.class.getClassLoader()); }
        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] b = classes.get(name);
            if (b == null) throw new ClassNotFoundException(name);
            return defineClass(name, b, 0, b.length);
        }
    }

    /** Minimal intermediary BufferBuilder stand-in with the 1.21.11 lineWidth bytecode shape. */
    static byte[] bufferBuilderWithLineWidth() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC, "net/minecraft/class_287", null, "java/lang/Object",
                new String[] {"net/minecraft/class_4588"});
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PRIVATE, "beginElement", "()J", null, null);
        mv.visitCode();
        mv.visitLdcInsn(0x12345678L);
        mv.visitInsn(LRETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "method_75298", "(F)Lnet/minecraft/class_4588;", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "net/minecraft/class_287", "beginElement", "()J", false);
        mv.visitVarInsn(FLOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, "org/lwjgl/system/MemoryUtil", "memPutFloat", "(JF)V", false);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();

        // The HUD constructor also reaches a different BufferBuilder float-write method.
        mv = cw.visitMethod(ACC_PUBLIC, "method_22912", "(F)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESPECIAL, "net/minecraft/class_287", "beginElement", "()J", false);
        mv.visitVarInsn(FLOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, "org/lwjgl/system/MemoryUtil", "memPutFloat", "(JF)V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Stub records the integer store and deliberately fails if the float store remains. */
    static byte[] memoryUtilStub() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC, "org/lwjgl/system/MemoryUtil", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "lastAddress", "J", null, null).visitEnd();
        cw.visitField(ACC_PUBLIC | ACC_STATIC, "lastBits", "I", null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "memPutFloat", "(JF)V", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, "java/lang/AssertionError");
        mv.visitInsn(DUP);
        mv.visitLdcInsn("unsafe float store must be replaced");
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/AssertionError", "<init>", "(Ljava/lang/Object;)V", false);
        mv.visitInsn(ATHROW);
        mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "memPutInt", "(JI)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(LLOAD, 0);
        mv.visitFieldInsn(PUTSTATIC, "org/lwjgl/system/MemoryUtil", "lastAddress", "J");
        mv.visitVarInsn(ILOAD, 2);
        mv.visitFieldInsn(PUTSTATIC, "org/lwjgl/system/MemoryUtil", "lastBits", "I");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    static byte[] vertexConsumerInterface() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(V1_8, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, "net/minecraft/class_4588",
                null, "java/lang/Object", null);
        cw.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, "method_75298",
                "(F)Lnet/minecraft/class_4588;", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test public void arm32LineWidthWorkaroundPreservesVertexElementUsingIntegerStore() throws Exception {
        byte[] patched = HostAgent.patchArm32BufferBuilderLineWidth(bufferBuilderWithLineWidth());
        assertNotNull("1.21.11 intermediary BufferBuilder should be recognised", patched);
        Loader loader = new Loader();
        loader.classes.put("net.minecraft.class_4588", vertexConsumerInterface());
        loader.classes.put("net.minecraft.class_287", patched);
        loader.classes.put("org.lwjgl.system.MemoryUtil", memoryUtilStub());
        Class<?> type = loader.loadClass("net.minecraft.class_287");
        Object builder = type.getConstructor().newInstance();
        Object returned = type.getMethod("method_75298", float.class).invoke(builder, 2.0f);
        assertSame(builder, returned);
        Class<?> memory = loader.loadClass("org.lwjgl.system.MemoryUtil");
        assertEquals(0x12345678L, memory.getField("lastAddress").getLong(null));
        assertEquals(Float.floatToRawIntBits(2.0f), memory.getField("lastBits").getInt(null));

        type.getMethod("method_22912", float.class).invoke(builder, -3.5f);
        assertEquals("method_22912 must also avoid Unsafe.putFloat", 0x12345678L,
                memory.getField("lastAddress").getLong(null));
        assertEquals(Float.floatToRawIntBits(-3.5f), memory.getField("lastBits").getInt(null));
    }


    @Test public void transformerActivatesForAndroidArm32HotSpotProperties() {
        String[] keys = {"os.arch", "sun.arch.data.model", "java.vm.name", "java.runtime.name", "os.version"};
        String[] before = new String[keys.length];
        for (int i = 0; i < keys.length; i++) before[i] = System.getProperty(keys[i]);
        try {
            System.setProperty("os.arch", "arm");
            System.setProperty("sun.arch.data.model", "32");
            System.setProperty("java.vm.name", "OpenJDK 32-Bit Server VM");
            System.setProperty("java.runtime.name", "OpenJDK Runtime Environment");
            System.setProperty("os.version", "Android-13");
            byte[] patched = new HostAgent.Transformer().transform(null, "net/minecraft/class_287",
                    null, null, bufferBuilderWithLineWidth());
            assertNotNull("Android HotSpot ARM32 must activate the 1.21.11 workaround", patched);
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (before[i] == null) System.clearProperty(keys[i]); else System.setProperty(keys[i], before[i]);
            }
        }
    }

    @Test public void transformerLeavesArm64AndDesktopArm32Unchanged() {
        String[] keys = {"os.arch", "sun.arch.data.model", "java.vm.name", "java.runtime.name", "os.version"};
        String[] before = new String[keys.length];
        for (int i = 0; i < keys.length; i++) before[i] = System.getProperty(keys[i]);
        try {
            HostAgent.Transformer transformer = new HostAgent.Transformer();
            System.setProperty("os.arch", "aarch64");
            System.setProperty("sun.arch.data.model", "64");
            System.setProperty("java.vm.name", "OpenJDK 64-Bit Server VM");
            System.setProperty("java.runtime.name", "OpenJDK Runtime Environment");
            System.setProperty("os.version", "Android-13");
            assertNull("ARM64 must not receive the ARM32 bytecode patch",
                    transformer.transform(null, "net/minecraft/class_287", null, null, bufferBuilderWithLineWidth()));

            System.setProperty("os.arch", "arm");
            System.setProperty("sun.arch.data.model", "32");
            System.setProperty("os.version", "Linux-6.1");
            assertNull("desktop ARM32 must not receive the Android-only patch",
                    transformer.transform(null, "net/minecraft/class_287", null, null, bufferBuilderWithLineWidth()));
        } finally {
            for (int i = 0; i < keys.length; i++) {
                if (before[i] == null) System.clearProperty(keys[i]); else System.setProperty(keys[i], before[i]);
            }
        }
    }

    @Test public void vulkanCleanupUsesOldSemaphoreCountWhenSwapchainGrowsOrShrinks() throws Exception {
        String name = "net.vulkanmod.vulkan.Renderer";
        byte[] original;
        try (java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            assertNotNull(in);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] block = new byte[4096]; int n;
            while ((n = in.read(block)) != -1) buf.write(block, 0, n);
            original = buf.toByteArray();
        }
        byte[] patched = HostAgent.patchVulkanSync(original);
        assertNotNull(patched);
        assertNull(HostAgent.patchVulkanSync(patched));
        Loader loader = new Loader();
        loader.classes.put(name, patched);
        Class<?> type = loader.findClass(name);
        for (int newCount : new int[] { 9, 4, 8 }) {
            Object renderer = type.getConstructor(int.class, int.class).newInstance(8, newCount);
            type.getMethod("cleanup").invoke(renderer);
            assertEquals(8, type.getField("destroyed").getInt(renderer));
        }
    }

    @Test public void vanillaVideoFallbackIsARealClickableGridEntry() throws Exception {
        String name = "net.minecraft.client.gui.screens.options.OptionsScreen";
        byte[] original;
        try (java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
            assertNotNull(in);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[4096]; int n; while ((n = in.read(b)) != -1) buf.write(b, 0, n);
            original = buf.toByteArray();
        }
        HostAgent.Transformer transformer = new HostAgent.Transformer();
        byte[] patched = transformer.transform(null, name.replace('.', '/'), null, null, original);
        assertNotNull("26.1.2 VulkanMod options screen must be recognised", patched);
        assertNull("already patched classes must not be modified again", HostAgent.patchOptionsScreenFallback(patched));
        Loader loader = new Loader(); loader.classes.put(name, patched);
        Class<?> type = loader.findClass(name); // define in a fresh loader: JVM verifies the generated code
        net.minecraft.client.Minecraft mc = new net.minecraft.client.Minecraft();
        net.minecraft.client.Options opts = new net.minecraft.client.Options();
        Object screen = type.getConstructor(net.minecraft.client.Minecraft.class, net.minecraft.client.Options.class).newInstance(mc, opts);
        type.getMethod("init").invoke(screen);
        net.minecraft.client.gui.layouts.GridLayout.RowHelper row =
                (net.minecraft.client.gui.layouts.GridLayout.RowHelper)type.getField("row").get(screen);
        assertEquals(2, row.entries.size());
        net.minecraft.client.gui.components.Button mod = (net.minecraft.client.gui.components.Button)row.entries.get(0);
        net.minecraft.client.gui.components.Button fallback = (net.minecraft.client.gui.components.Button)row.entries.get(1);
        assertEquals("Video Settings (Vanilla)", ((net.minecraft.network.chat.MutableComponent)fallback.label).value);
        mod.press(); assertTrue(mc.current instanceof net.vulkanmod.config.gui.VOptionScreen);
        fallback.press();
        assertTrue(mc.current instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen);
        net.minecraft.client.gui.screens.options.VideoSettingsScreen vanilla =
                (net.minecraft.client.gui.screens.options.VideoSettingsScreen) mc.current;
        assertSame(screen, vanilla.parent); assertSame(opts, vanilla.options);
    }

    /** test/PlayerList: (Object, Object, Object, int) constructor storing maxPlayers. */
    static byte[] playerList() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC, "test/PlayerList", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC, "maxPlayers", "I", null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0); mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(ALOAD, 0); mv.visitVarInsn(ILOAD, 4); mv.visitFieldInsn(PUTFIELD, "test/PlayerList", "maxPlayers", "I");
        mv.visitInsn(RETURN); mv.visitMaxs(0, 0); mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** test/IntegratedPlayerList: super(a, b, c, 8) with a branch before it, plus the SocketAddress login check. */
    static byte[] integratedPlayerList() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC, "test/IntegratedPlayerList", null, "test/PlayerList", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0); mv.visitVarInsn(ALOAD, 1); mv.visitVarInsn(ALOAD, 2); mv.visitVarInsn(ALOAD, 3);
        mv.visitIntInsn(BIPUSH, 8);
        mv.visitMethodInsn(INVOKESPECIAL, "test/PlayerList", "<init>", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)V", false);
        // a branch after super() so the class carries a stack map frame
        Label skip = new Label();
        mv.visitVarInsn(ALOAD, 1); mv.visitJumpInsn(IFNULL, skip);
        mv.visitInsn(NOP);
        mv.visitLabel(skip);
        mv.visitInsn(RETURN); mv.visitMaxs(0, 0); mv.visitEnd();
        mv = cw.visitMethod(ACC_PUBLIC, "canPlayerLogin", "(Ljava/net/SocketAddress;Ljava/lang/Object;)Ljava/lang/Object;", null, null);
        mv.visitCode(); mv.visitInsn(ACONST_NULL); mv.visitInsn(ARETURN); mv.visitMaxs(0, 0); mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** test/IntegratedServer: publishedPort + publishServer(int)Z with two returns inside a try block + unpublishServer. */
    static byte[] integratedServer() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V1_8, ACC_PUBLIC, "test/IntegratedServer", null, "java/lang/Object", null);
        cw.visitField(ACC_PRIVATE, "publishedPort", "I", null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode(); mv.visitVarInsn(ALOAD, 0); mv.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(ALOAD, 0); mv.visitInsn(ICONST_M1); mv.visitFieldInsn(PUTFIELD, "test/IntegratedServer", "publishedPort", "I");
        mv.visitInsn(RETURN); mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "publishServer", "(I)Z", null, null);
        mv.visitCode();
        Label start = new Label(), end = new Label(), handler = new Label(), fail = new Label();
        mv.visitTryCatchBlock(start, end, handler, "java/lang/RuntimeException");
        mv.visitLabel(start);
        mv.visitVarInsn(ILOAD, 1); mv.visitJumpInsn(IFLE, fail);
        mv.visitVarInsn(ALOAD, 0); mv.visitVarInsn(ILOAD, 1); mv.visitFieldInsn(PUTFIELD, "test/IntegratedServer", "publishedPort", "I");
        mv.visitInsn(ICONST_1); mv.visitInsn(IRETURN);
        mv.visitLabel(fail);
        mv.visitInsn(ICONST_0); mv.visitInsn(IRETURN);
        mv.visitLabel(end);
        mv.visitLabel(handler);
        mv.visitInsn(POP); mv.visitInsn(ICONST_0); mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "getMaxPlayers", "()I", null, null);
        mv.visitCode(); mv.visitIntInsn(BIPUSH, 8); mv.visitInsn(IRETURN); mv.visitMaxs(0, 0); mv.visitEnd();

        mv = cw.visitMethod(ACC_PUBLIC, "unpublishServer", "()V", null, null);
        mv.visitCode(); mv.visitVarInsn(ALOAD, 0); mv.visitInsn(ICONST_M1); mv.visitFieldInsn(PUTFIELD, "test/IntegratedServer", "publishedPort", "I");
        mv.visitInsn(RETURN); mv.visitMaxs(0, 0); mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test public void liftsThePlayerLimitFromTheSystemProperty() throws Exception {
        byte[] patched = HostAgent.patchPlayerLimit(integratedPlayerList());
        assertNotNull("the integrated player list must be recognised", patched);
        Loader l = new Loader();
        l.classes.put("test.PlayerList", playerList());
        l.classes.put("test.IntegratedPlayerList", patched);
        Class<?> c = l.loadClass("test.IntegratedPlayerList");
        Constructor<?> k = c.getConstructor(Object.class, Object.class, Object.class);
        String before = System.getProperty(HostAgent.PROPERTY);
        try {
            System.clearProperty(HostAgent.PROPERTY);
            assertEquals(8, c.getField("maxPlayers").getInt(k.newInstance("a", "b", "c")));
            System.setProperty(HostAgent.PROPERTY, "32");
            assertEquals(32, c.getField("maxPlayers").getInt(k.newInstance("a", "b", "c")));
            System.setProperty(HostAgent.PROPERTY, "512");
            assertEquals(512, c.getField("maxPlayers").getInt(k.newInstance(null, "b", "c")));
        } finally {
            if (before == null) System.clearProperty(HostAgent.PROPERTY); else System.setProperty(HostAgent.PROPERTY, before);
        }
    }

    @Test public void leavesOtherClassesAlone() {
        assertNull(HostAgent.patchPlayerLimit(playerList()));
        assertNull(HostAgent.patchPublish(playerList()));
        assertNull(HostAgent.patchPlayerLimit(integratedServer()));
    }

    @Test public void printsPublishAndUnpublishLines() throws Exception {
        byte[] patched = HostAgent.patchPublish(integratedServer());
        assertNotNull(patched);
        Loader l = new Loader();
        l.classes.put("test.IntegratedServer", patched);
        Class<?> c = l.loadClass("test.IntegratedServer");
        Object srv = c.getConstructor().newInstance();
        Method publish = c.getMethod("publishServer", int.class);
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, "UTF-8"));
        try {
            assertEquals(Boolean.TRUE, publish.invoke(srv, 25565));
            assertEquals(Boolean.FALSE, publish.invoke(srv, 0));
            c.getMethod("unpublishServer").invoke(srv);
        } finally {
            System.setOut(old);
        }
        String out = buf.toString("UTF-8");
        String before = System.getProperty(HostAgent.PROPERTY);
        try {
            System.clearProperty(HostAgent.PROPERTY);
            assertEquals(8, c.getMethod("getMaxPlayers").invoke(srv));
            System.setProperty(HostAgent.PROPERTY, "64");
            assertEquals(64, c.getMethod("getMaxPlayers").invoke(srv));
        } finally {
            if (before == null) System.clearProperty(HostAgent.PROPERTY); else System.setProperty(HostAgent.PROPERTY, before);
        }
        assertTrue(HostAgent.patchIntegratedServer(integratedServer()).limit);
        assertTrue(out, out.contains("[cs-host] published=true port=25565"));
        assertTrue(out, out.contains("[cs-host] published=false port=25565"));
        assertTrue(out, out.contains("[cs-host] Stopping server publish"));
    }

    @Test public void transformerFiltersCheaply() {
        HostAgent.Transformer t = new HostAgent.Transformer();
        assertNull(t.transform(null, "java/lang/String", null, null, new byte[]{1, 2, 3}));
        assertNull(t.transform(null, "test/PlayerList", null, null, playerList()));
        assertNotNull(t.transform(null, "test/IntegratedPlayerList", null, null, integratedPlayerList()));
    }
}
