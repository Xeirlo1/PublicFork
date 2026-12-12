package pro.cslauncher.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pro.cslauncher.app.Services
import pro.cslauncher.app.ui.LauncherViewModel
import pro.cslauncher.app.ui.theme.*
import java.nio.file.Files

private data class LibraryCategory(val section: ContentSection, val icon: String, val number: String, val description: String, val color: Color)

/** A responsive, animated dashboard for the selected instance's installed content. */
@Composable
fun ManagerScreen(vm: LauncherViewModel, open: (ContentSection) -> Unit, browse: () -> Unit) {
    val p = LocalPalette.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val profile = ui.selected
    val categories = remember {
        listOf(
            LibraryCategory(ContentSection.MODS, "pickaxe", "01", "Your installed mods", Color(0xFFFF4FD8)),
            LibraryCategory(ContentSection.RESOURCE_PACKS, "painting", "02", "Textures, sounds & visuals", Color(0xFFFF4FD8)),
            LibraryCategory(ContentSection.SHADERS, "sun", "03", "Lighting & visual effects", Color(0xFFFF4FD8))
        )
    }
    val counts by produceState<Map<ContentSection, Int>>(emptyMap(), profile?.id, profile?.gameDirMode) {
        value = withContext(Dispatchers.IO) {
            if (profile == null || profile.isCsEngine || profile.isNativeEngine) emptyMap() else runCatching {
                val root = profile.gameDir(Services.dirs)
                mapOf(ContentSection.MODS to "mods", ContentSection.RESOURCE_PACKS to "resourcepacks", ContentSection.SHADERS to "shaderpacks").mapValues { (section, folder) ->
                    val dir = root.resolve(folder)
                    if (!Files.isDirectory(dir)) 0 else Files.list(dir).use { files ->
                        files.filter { file ->
                            val n = file.fileName.toString().lowercase()
                            if (section == ContentSection.MODS) n.endsWith(".jar") || n.endsWith(".jar.disabled")
                            else !n.startsWith(".") && (Files.isDirectory(file) || n.endsWith(".zip"))
                        }.count().toInt()
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().staggerIn(0), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("YOUR LIBRARY  /  CONTENT MANAGER", color = p.accent, fontSize = 9.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text("Make it yours.", color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Black, maxLines = 1)
                Text(profile?.let { "Managing ${it.name}" } ?: "Select an instance to manage your content",
                    color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassButton("Discover", browse, style = GlassStyle.PRIMARY, icon = "search", height = 36.dp, fontSize = 10.sp)
        }
        if (ui.gameRunning || ui.engineRunning || ui.launching) {
            Text("Close the game before changing its content.", color = p.warning, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(GridCells.Adaptive(205.dp), Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 14.dp)) {
            itemsIndexed(categories, key = { _, item -> item.section.name }) { i, category ->
                GlassCard(Modifier.fillMaxWidth().height(174.dp).staggerIn(i + 1), padding = 0.dp,
                    onClick = if (profile != null) ({ open(category.section) }) else null) {
                    Column(Modifier.fillMaxSize()
                        .background(Brush.verticalGradient(listOf(category.color.copy(alpha = .16f), Color.Transparent, Color(0x28000000))))
                        .padding(13.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                                .background(category.color.copy(alpha = .20f)).border(1.dp, category.color.copy(alpha = .35f), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center) {
                                AppIcon(category.icon, size = 21.dp, tint = category.color)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(category.number, color = category.color.copy(alpha = .65f), fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(category.section.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(category.description, color = p.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val count = counts[category.section]
                            Box(Modifier.size(6.dp).background(category.color, CircleShape))
                            Spacer(Modifier.width(5.dp))
                            Text(if (count != null) "$count INSTALLED" else "YOUR LIBRARY", color = category.color, fontWeight = FontWeight.Bold, fontSize = 9.sp)
                            Spacer(Modifier.weight(1f))
                            Text(if (profile == null) "SELECT INSTANCE" else "OPEN  →", color = p.text, fontWeight = FontWeight.Bold, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}
