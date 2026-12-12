package pro.cslauncher.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*

/** Third-party and upstream credits retained by the Arclight Launcher build. */
private data class Credit(val name: String, val by: String, val licence: String, val use: String, val url: String? = null, val licenceAsset: String? = null)

private data class CreditGroup(val title: String, val icon: String, val items: List<Credit>)

private val CREDITS = listOf(
    CreditGroup("Game runtime", "cube", listOf(
        Credit("OpenJDK 8 / 17 / 21 / 25 for Android", "AngelAuraMC and the OpenJDK community", "GPL-2.0 with Classpath Exception", "The Java runtime Minecraft runs on", "https://github.com/AngelAuraMC"),
        Credit("OpenJDK unpack200", "The OpenJDK community", "GPL-2.0 with Classpath Exception", "Expands the .pack class libraries of imported Java 8 runtimes", "https://github.com/openjdk/jdk8u", "licenses/OpenJDK-GPL-2.0-with-Classpath-Exception.txt"),
        Credit("LWJGL 3", "The LWJGL team", "BSD-3-Clause", "Game bindings (OpenGL, OpenAL, GLFW, Vulkan…)", "https://www.lwjgl.org"),
        Credit("OpenAL Soft", "Chris Robinson and contributors", "LGPL-2.0+", "Game sound", "https://openal-soft.org"),
        Credit("libffi · FreeType · XZ for Java", "Their authors", "MIT · FTL · 0BSD", "Native helpers and runtime unpacking"),
        Credit("shaderc · glslang · SPIRV-Tools · SPIRV-Cross", "Google, Khronos Group and contributors", "Apache-2.0 / BSD-3 / MIT", "Shader compilers for Minecraft 26.x"),
        Credit("JNA (Android dispatch library)", "The JNA project", "Apache-2.0", "Native access for mods that need it"),
        Credit("LLVM libc++", "The LLVM project", "Apache-2.0 with LLVM exception", "C++ runtime for Java 25"),
    )),
    CreditGroup("Renderers & graphics drivers", "chart", listOf(
        Credit("GL4ES", "ptitSeb and contributors", "MIT", "OpenGL 2.1 → OpenGL ES renderer", "https://github.com/ptitSeb/gl4es"),
        Credit("MobileGlues", "MobileGL-Dev", "LGPL-2.1", "OpenGL 4.x → OpenGL ES 3 renderer (with our patches)", "https://github.com/MobileGL-Dev/MobileGlues", "licenses/LGPL-2.1.txt"),
        Credit("CSGE", "Craft Studio (CS Launcher Plus), based on MobileGlues", "LGPL-2.1", "Alternative OpenGL 4.x renderer", null, "licenses/CSGE-README.txt"),
        Credit("LTW (Large Thin Wrapper)", "artDev, SerpentSpirale, CADIndie (MojoLauncher); shipped in CS Launcher Plus", "LGPL-3.0", "Thin OpenGL core → OpenGL ES 3 renderer", "https://github.com/MojoLauncher/LTW", "licenses/LTW-README.txt"),
        Credit("Krypton Wrapper (NG-GL4ES)", "BZLZHH, based on gl4es by ptitSeb (Sebastien Chevalier) and Ryan Hileman", "MIT", "GL4ES with modern shaders, Minecraft 1.13 – 26.2", "https://github.com/BZLZHH/NG-GL4ES", "licenses/Krypton-Wrapper-MIT.txt"),
        Credit("ANGLE", "Google and the ANGLE authors (packaged by AngelAuraMC)", "BSD-3-Clause", "OpenGL ES over Vulkan for GL4ES on ANGLE", "https://chromium.googlesource.com/angle/angle", "licenses/ANGLE-BSD-3-Clause.txt"),
        Credit("Mesa (Zink, OSMesa, Turnip)", "The Mesa 3D project", "MIT", "OpenGL over Vulkan, and the Turnip Vulkan driver for Adreno GPUs", "https://mesa3d.org", "licenses/Mesa-Turnip-licenses.txt"),
        Credit("libadrenotools · liblinkernsbypass", "bylaws and contributors", "BSD-2-Clause", "Loading the bundled Vulkan driver", "https://github.com/bylaws/libadrenotools", "licenses/libadrenotools-BSD-2-Clause.txt"),
    )),
    CreditGroup("Friends, hosting & presence", "group", listOf(
        Credit("e4mc (cs_e4mc)", "The e4mc authors, packaged by Craft Studio", "MIT", "Sharing worlds with friends over the internet", null, "licenses/cs_e4mc-MIT.txt"),
        Credit("ASM", "OW2 consortium", "BSD-3-Clause", "The host agent that lifts the LAN player limit", "https://asm.ow2.io", "licenses/ASM-BSD-3-Clause.txt"),
        Credit("Discord Social SDK", "Discord Inc.", "Discord Developer Terms", "Rich Presence on your Discord profile", "https://discord.com/developers"),
        Credit("authlib-injector", "yushijinhun and contributors", "AGPL-3.0 (downloaded, not bundled)", "Ely.by and custom skin-server accounts", "https://github.com/yushijinhun/authlib-injector"),
    )),
    CreditGroup("App building blocks", "settings", listOf(
        Credit("Kotlin · kotlinx.coroutines · kotlinx.serialization", "JetBrains", "Apache-2.0", "The language and its libraries", "https://kotlinlang.org"),
        Credit("Android Jetpack & Jetpack Compose", "Google / The Android Open Source Project", "Apache-2.0", "The whole user interface", "https://developer.android.com/jetpack"),
        Credit("Material Symbols", "Google", "Apache-2.0", "The simple icons", "https://fonts.google.com/icons", "licenses/Material-Symbols-Apache-2.0.txt"),
        Credit("SDL3 headers", "Sam Lantinga and the SDL contributors", "zlib", "Compile-time types for our own SDL3 layer", "https://libsdl.org"),
    )),
    CreditGroup("Services & content", "download", listOf(
        Credit("Modrinth", "Rinth, Inc.", "Modrinth API terms", "Mods, modpacks, resource packs and shaders", "https://modrinth.com"),
        Credit("CurseForge", "Overwolf", "CurseForge API terms", "Mods, packs, worlds and datapacks", "https://www.curseforge.com"),
        Credit("Fabric · Quilt · Forge · NeoForge", "Their teams", "Apache-2.0 / LGPL", "Mod loaders, installed from their official servers"),
        Credit("OptiFine", "sp614x", "OptiFine licence (downloaded from optifine.net, never redistributed)", "OptiFine instances", "https://optifine.net"),
        Credit("Ely.by", "Ely.by team", "—", "Free accounts and skins", "https://ely.by"),
        Credit("BMCLAPI", "bangbang93", "—", "Download mirror used when an official server is unreachable", "https://bmclapidoc.bangbang93.com"),
    )),
    CreditGroup("Thanks & inspiration", "star", listOf(
        Credit("PojavLauncher · Mojo Launcher", "Their teams", "LGPL-3.0", "Their control-layout formats can be imported. No launcher code was copied.", "https://github.com/PojavLauncherTeam/PojavLauncher"),
        Credit("Zalith Launcher 2", "MovTery and the Zalith team", "GPL-3.0", "The virtual mouse behaviour was modelled on it. No code or images were copied.", "https://github.com/ZalithLauncher/ZalithLauncher2"),
        Credit("Voice guide", "Generated with Google AI Studio", "—", "The spoken page explanations (a generated voice, not a human recording)"),
    )),
)

/** A focused about page; detailed attribution and licences remain one tap away. */
@Composable
fun AboutScreen(vm: LauncherViewModel, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var reading by remember { mutableStateOf<Pair<String, String>?>(null) }
    var credits by remember { mutableStateOf(false) }
    fun browse(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { vm.toast("Could not open the browser") }
    fun asset(path: String): String? = runCatching { ctx.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (credits) "Credits & licences" else "About", if (credits) ({ credits = false }) else onBack)
        if (credits) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                item("horizonTitle") { SectionTitle("Special thanks", Modifier.padding(top = 0.dp)) }
                item("horizon") { HorizonCard(::browse) { t -> reading = t to (asset(t) ?: "Licence text not found") } }
                CREDITS.forEach { g ->
                    item("t-${g.title}") { SectionTitle(g.title) }
                    itemsIndexed(g.items, key = { _, c -> g.title + c.name }) { i, c ->
                        GlassCard(Modifier.fillMaxWidth().staggerIn(i), padding = 10.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.name, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 15.sp)
                                    Text("${c.by} · ${c.licence}", color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
                                    Text(c.use, color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
                                }
                                c.licenceAsset?.let { a -> Spacer(Modifier.width(6.dp)); GlassIconButton("book", "Licence of ${c.name}", { reading = c.name to (asset(a) ?: "Licence text not found") }, size = 30.dp) }
                                c.url?.let { u -> Spacer(Modifier.width(6.dp)); GlassIconButton("link", "Open ${c.name}", { browse(u) }, size = 30.dp) }
                            }
                        }
                    }
                }
                item("end") {
                    Text("Full dependency and licence details are available in the source. LGPL/GPL libraries remain separate, replaceable shared libraries.",
                        color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth >= 650.dp
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassCard(Modifier.fillMaxWidth().staggerIn(0), padding = 18.dp, strong = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconChip("bolt", Tint.MINT, 54.dp); Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("ARCLIGHT", color = p.accent, fontWeight = FontWeight.Bold, fontSize = 9.sp, letterSpacing = 2.sp)
                                Text("Arclight Launcher", color = p.text, fontWeight = FontWeight.Black, fontSize = 22.sp)
                                Text("Your worlds. Your way.", color = p.textSecondary, fontSize = 11.sp)
                            }
                        }
                        Text("A customized Minecraft: Java Edition launcher for Android. Includes work from CS Launcher X by Craft Studio Team.",
                            color = p.textSecondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 12.dp))
                    }
                    if (wide) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AboutCommunity(Modifier.weight(1f), ::browse)
                            AboutCredits(Modifier.weight(1f)) { credits = true }
                        }
                    } else {
                        AboutCommunity(Modifier.fillMaxWidth(), ::browse)
                        AboutCredits(Modifier.fillMaxWidth()) { credits = true }
                    }
                    GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconChip("info", Tint.SLATE, 34.dp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Important", color = p.text, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text("Not affiliated with Mojang or Microsoft. Minecraft is a trademark of Mojang Synergies AB. You need your own copy of Minecraft: Java Edition.",
                                    color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    reading?.let { (title, text) ->
        GlassDialog({ reading = null }, title, icon = "book", buttons = { GlassButton("Close", { reading = null }) }) {
            Text(text, color = p.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
        }
    }
}

@Composable
private fun AboutCommunity(modifier: Modifier = Modifier, browse: (String) -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip("group", Tint.INDIGO, 36.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Join the community", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("Community updates and support from the original project team.", color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("Discord", { browse("https://discord.gg/GRR4BUx5kw") }, style = GlassStyle.PRIMARY, icon = "group", height = 34.dp, fontSize = 10.sp)
            GlassButton("YouTube", { browse("https://youtube.com/@craft-studio-official?si=oQ1Yr8QIreeiQ4IU") }, icon = "play", height = 34.dp, fontSize = 10.sp)
        }
    }
}

@Composable
private fun AboutCredits(modifier: Modifier = Modifier, open: () -> Unit) {
    val p = LocalPalette.current
    GlassCard(modifier, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip("book", Tint.MINT, 36.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Built together", color = p.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("The people, projects and open-source licences behind the launcher.", color = p.textSecondary, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
        GlassButton("Credits & licences", open, Modifier.padding(top = 12.dp), icon = "book", height = 34.dp, fontSize = 10.sp)
    }
}

/** Horizon gets the big card: the CS Engine is Horizon, built by Ludovic Marie and the Horizon contributors. */
@Composable
private fun HorizonCard(browse: (String) -> Unit, read: (String) -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val bundled = remember { pro.cslauncher.app.engine.CsEngine.isBundled(ctx) }
    GlassCard(Modifier.fillMaxWidth().staggerIn(0), selected = true, padding = 14.dp, strong = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip("csengine", Tint.MINT, 46.dp); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                GlassTitle("Horizon", fontSize = 16.sp)
                Text("by Ludovic Marie (@ludovic111) and the Horizon contributors · MIT licence", color = p.textSecondary, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
        Text("The CS Engine in this launcher is Horizon: Minecraft: Java Edition 26.3 rewritten from scratch in Rust and checked against the real game by hundreds of differential tests. " +
            "Its speed, its native touch support and its look are their work. Thank you, Ludovic and everyone who builds Horizon!",
            color = p.text, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 10.dp))
        Text("Horizon itself also credits wgpu (gfx-rs), winit, Pixelify Sans, Pixelarticons and AMD FidelityFX; see its third-party notices.",
            color = p.textMuted, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton("GitHub", { browse("https://github.com/horizon-rust/horizon") }, icon = "link", height = 32.dp, fontSize = 10.sp, style = GlassStyle.PRIMARY)
            GlassButton("playhorizon.dev", { browse("https://playhorizon.dev") }, icon = "link", height = 32.dp, fontSize = 10.sp)
            if (bundled) {
                GlassButton("Licence", { read(pro.cslauncher.app.engine.CsEngine.ASSET_LICENSE) }, icon = "book", height = 32.dp, fontSize = 10.sp)
                GlassButton("Notices", { read(pro.cslauncher.app.engine.CsEngine.ASSET_NOTICES) }, icon = "book", height = 32.dp, fontSize = 10.sp)
            }
        }
    }
}

