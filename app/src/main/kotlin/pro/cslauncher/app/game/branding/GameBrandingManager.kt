package pro.cslauncher.app.game.branding

import android.content.Context
import pro.cslauncher.core.util.CsLog
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Arclight Game Branding Engine (Ported from CSL2).
 * Customizes the Minecraft game's home screen, title, 360 panorama, cyber buttons,
 * dark loading screen, and splash texts entirely via generated resource pack.
 */
object GameBrandingManager {
    private const val TAG = "GameBranding"
    const val PACK_DIR_NAME = "Arclight Launcher"
    const val PACK_ENTRY = "file/$PACK_DIR_NAME"
    private const val ASSET_DIR = "cs_branding"

    /** Mapping from asset name to path inside the resource pack */
    private val TEXTURE_MAPPINGS = mapOf(
        "pack.png" to "pack.png",
        "splashes.txt" to "assets/minecraft/texts/splashes.txt",
        "lang_overrides.json" to "assets/minecraft/lang/en_us.json",
        "minecraft.png" to "assets/minecraft/textures/gui/title/minecraft.png",
        "edition.png" to "assets/minecraft/textures/gui/title/edition.png",
        "panorama_0.png" to "assets/minecraft/textures/gui/title/background/panorama_0.png",
        "panorama_1.png" to "assets/minecraft/textures/gui/title/background/panorama_1.png",
        "panorama_2.png" to "assets/minecraft/textures/gui/title/background/panorama_2.png",
        "panorama_3.png" to "assets/minecraft/textures/gui/title/background/panorama_3.png",
        "panorama_4.png" to "assets/minecraft/textures/gui/title/background/panorama_4.png",
        "panorama_5.png" to "assets/minecraft/textures/gui/title/background/panorama_5.png",
        "button.png" to "assets/minecraft/textures/gui/sprites/widget/button.png",
        "button.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/button.png.mcmeta",
        "button_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/button_highlighted.png",
        "button_highlighted.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/button_highlighted.png.mcmeta",
        "button_disabled.png" to "assets/minecraft/textures/gui/sprites/widget/button_disabled.png",
        "button_disabled.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/button_disabled.png.mcmeta",
        "slider.png" to "assets/minecraft/textures/gui/sprites/widget/slider.png",
        "slider.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/slider.png.mcmeta",
        "slider_handle.png" to "assets/minecraft/textures/gui/sprites/widget/slider_handle.png",
        "slider_handle.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/slider_handle.png.mcmeta",
        "slider_handle_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/slider_handle_highlighted.png",
        "slider_handle_highlighted.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/slider_handle_highlighted.png.mcmeta",
        "text_field.png" to "assets/minecraft/textures/gui/sprites/widget/text_field.png",
        "text_field.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/text_field.png.mcmeta",
        "text_field_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/text_field_highlighted.png",
        "text_field_highlighted.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/text_field_highlighted.png.mcmeta",
        "checkbox.png" to "assets/minecraft/textures/gui/sprites/widget/checkbox.png",
        "checkbox_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/checkbox_highlighted.png",
        "checkbox_selected.png" to "assets/minecraft/textures/gui/sprites/widget/checkbox_selected.png",
        "checkbox_selected_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/checkbox_selected_highlighted.png",
        "scroller.png" to "assets/minecraft/textures/gui/sprites/widget/scroller.png",
        "scroller.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/scroller.png.mcmeta",
        "scroller_background.png" to "assets/minecraft/textures/gui/sprites/widget/scroller_background.png",
        "scroller_background.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/scroller_background.png.mcmeta",
        "tab.png" to "assets/minecraft/textures/gui/sprites/widget/tab.png",
        "tab.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/tab.png.mcmeta",
        "tab_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/tab_highlighted.png",
        "tab_highlighted.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/tab_highlighted.png.mcmeta",
        "tab_selected.png" to "assets/minecraft/textures/gui/sprites/widget/tab_selected.png",
        "tab_selected.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/tab_selected.png.mcmeta",
        "tab_selected_highlighted.png" to "assets/minecraft/textures/gui/sprites/widget/tab_selected_highlighted.png",
        "tab_selected_highlighted.png.mcmeta" to "assets/minecraft/textures/gui/sprites/widget/tab_selected_highlighted.png.mcmeta",
        "tab_header_background.png" to "assets/minecraft/textures/gui/sprites/widget/tab_header_background.png",
        "header_separator.png" to "assets/minecraft/textures/gui/sprites/widget/header_separator.png",
        "footer_separator.png" to "assets/minecraft/textures/gui/sprites/widget/footer_separator.png",
        "inworld_header_separator.png" to "assets/minecraft/textures/gui/sprites/widget/inworld_header_separator.png",
        "inworld_footer_separator.png" to "assets/minecraft/textures/gui/sprites/widget/inworld_footer_separator.png",
        "menu_background.png" to "assets/minecraft/textures/gui/sprites/widget/menu_background.png",
        "menu_list_background.png" to "assets/minecraft/textures/gui/sprites/widget/menu_list_background.png",
        "inworld_menu_background.png" to "assets/minecraft/textures/gui/sprites/widget/inworld_menu_background.png",
        "inworld_menu_list_background.png" to "assets/minecraft/textures/gui/sprites/widget/inworld_menu_list_background.png",
        "light_dirt_background.png" to "assets/minecraft/textures/gui/light_dirt_background.png"
    )

    /**
     * Applies Arclight game appearance or Vanilla look to the target game directory.
     * Called before Minecraft launches or when toggled in settings.
     */
    fun applyBranding(context: Context, gameDir: File, versionId: String, enabled: Boolean) {
        try {
            val packDir = File(gameDir, "resourcepacks/$PACK_DIR_NAME")
            if (enabled) {
                // 1. Ensure resource pack is generated
                generatePackIfNeeded(context, packDir, versionId)
                // 2. Enable in options.txt
                updateOptionsFile(File(gameDir, "options.txt"), enablePack = true)
                CsLog.i(TAG, "Applied Arclight custom game appearance to ${gameDir.name}")
            } else {
                // Disable in options.txt
                updateOptionsFile(File(gameDir, "options.txt"), enablePack = false)
                CsLog.i(TAG, "Restored Vanilla Game Home Screen for ${gameDir.name}")
            }
        } catch (e: Exception) {
            CsLog.w(TAG, "Failed to apply branding: ${e.message}")
        }
    }

    private fun generatePackIfNeeded(context: Context, packDir: File, versionId: String) {
        val marker = File(packDir, ".arclight-dynamic-branding.json")
        if (packDir.isDirectory && marker.isFile) {
            // Already generated and intact
            return
        }

        packDir.mkdirs()

        // Write pack.mcmeta with compatible pack format
        val packFormat = determinePackFormat(versionId)
        val mcmeta = """
            {
              "pack": {
                "pack_format": $packFormat,
                "description": "Arclight Launcher Game Appearance"
              }
            }
        """.trimIndent()
        File(packDir, "pack.mcmeta").writeText(mcmeta)

        // Copy branding assets
        val am = context.assets
        TEXTURE_MAPPINGS.forEach { (assetName, packRelPath) ->
            try {
                val destFile = File(packDir, packRelPath)
                destFile.parentFile?.mkdirs()
                am.open("$ASSET_DIR/$assetName").use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (e: Exception) {
                CsLog.w(TAG, "Could not copy branding asset $assetName: ${e.message}")
            }
        }

        // Write marker stamp
        marker.writeText("""{"generator": 4, "version": "$versionId", "pack_format": $packFormat}""")
    }

    private fun updateOptionsFile(optionsFile: File, enablePack: Boolean) {
        val lines = if (optionsFile.isFile) optionsFile.readLines().toMutableList() else mutableListOf()
        var packsIndex = -1
        var darkIndex = -1

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.startsWith("resourcePacks:")) packsIndex = i
            if (line.startsWith("darkMojangStudiosBackgroundColor:")) darkIndex = i
        }

        // Update resourcePacks list
        val currentPacksRaw = if (packsIndex >= 0) lines[packsIndex].substringAfter("resourcePacks:").trim() else "[]"
        val packEntries = parseJsonList(currentPacksRaw)

        // Remove previous branded pack entries before enabling the Arclight pack or restoring vanilla.
        packEntries.remove("file/CS-Dynamic-Branding") // legacy cleanup
        packEntries.remove("file/CS Launcher Plus") // migrate the previous branded pack
        if (enablePack) {
            if (!packEntries.contains(PACK_ENTRY)) {
                packEntries.add(PACK_ENTRY)
            }
        } else {
            packEntries.remove(PACK_ENTRY)
        }

        val newPacksLine = "resourcePacks:" + packEntries.joinToString(prefix = "[", postfix = "]", separator = ",") { "\"$it\"" }
        if (packsIndex >= 0) {
            lines[packsIndex] = newPacksLine
        } else {
            lines.add(newPacksLine)
        }

        // Update dark background
        val newDarkLine = "darkMojangStudiosBackgroundColor:${if (enablePack) "true" else "false"}"
        if (darkIndex >= 0) {
            lines[darkIndex] = newDarkLine
        } else {
            lines.add(newDarkLine)
        }

        // Write atomically
        val tmp = File(optionsFile.parentFile ?: File("."), "${optionsFile.name}.tmp")
        tmp.writeText(lines.joinToString("\n") + "\n")
        if (!tmp.renameTo(optionsFile)) {
            optionsFile.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun parseJsonList(raw: String): MutableList<String> {
        val list = mutableListOf<String>()
        val trimmed = raw.trim().removePrefix("[").removeSuffix("]")
        if (trimmed.isBlank()) return list
        val parts = trimmed.split(",")
        for (p in parts) {
            val clean = p.trim().removePrefix("\"").removeSuffix("\"").trim()
            if (clean.isNotEmpty()) {
                list.add(clean)
            }
        }
        return list
    }

    private fun determinePackFormat(versionId: String): Int {
        // Formats for recent versions: 1.21+ = 34, 1.20.5 = 32, 1.20.3 = 22, 1.20.2 = 18, 1.20 = 15, 1.19 = 9, 1.18 = 8, 1.17 = 7, 1.16 = 6
        return when {
            versionId.startsWith("1.21") -> 34
            versionId.startsWith("1.20.5") || versionId.startsWith("1.20.6") -> 32
            versionId.startsWith("1.20.3") || versionId.startsWith("1.20.4") -> 22
            versionId.startsWith("1.20.2") -> 18
            versionId.startsWith("1.20") -> 15
            versionId.startsWith("1.19") -> 9
            versionId.startsWith("1.18") -> 8
            versionId.startsWith("1.17") -> 7
            versionId.startsWith("1.16") -> 6
            else -> 34
        }
    }

    /** Resolves a SAF Document Tree Uri to an absolute filesystem path when possible. */
    fun resolvePathFromTreeUri(uri: android.net.Uri): String? {
        return runCatching {
            if (uri.scheme == "file") return@runCatching uri.path
            val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
            if (docId.startsWith("primary:")) {
                "/storage/emulated/0/" + docId.removePrefix("primary:")
            } else if (docId.contains(":")) {
                val parts = docId.split(":", limit = 2)
                "/storage/${parts[0]}/${parts[1]}"
            } else {
                "/storage/emulated/0/$docId"
            }
        }.getOrNull() ?: uri.path
    }
}
