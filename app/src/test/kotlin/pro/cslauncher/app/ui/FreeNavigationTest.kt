package pro.cslauncher.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Protect real destinations when the landscape launcher shell is redesigned. */
class FreeNavigationTest {
    private val src = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.exists() }
    private fun screen(name: String) = File(src, "pro/cslauncher/app/ui/screens/$name.kt").readText()

    @Test fun homeLinksToWorkingDestinations() {
        val home = screen("HomeScreen")
        for (target in listOf("vm.primaryAction()", "ProfilePickerDialog", "Tab.BROWSE", "Tab.PROFILES", "Tab.FRIENDS", "Overlay.Worlds", "Overlay.Controls", "Overlay.Accounts", "Tab.MANAGER", "Overlay.Content(ContentSection.RECORDINGS)", "center is intentionally left empty"))
            assertTrue("Home is missing $target", target in home)
    }

    @Test fun profileAndContentActionsRemainAvailable() {
        val profiles = screen("ProfilesScreen")
        for (action in listOf("CreateProfileDialog", "vm.playProfile", "vm.repair", "InstanceDetail", "vm.delete"))
            assertTrue("Profiles missing $action", action in profiles)
        val browse = screen("BrowseScreen")
        for (action in listOf("ModrinthCatalog", "CurseForgeCatalog", "ProfilePickerDialog", "SkinBrowserResults", "catalog.search"))
            assertTrue("Browse missing $action", action in browse)
    }
    @Test fun partnersLivesInTopRightHeaderNotLeftRail() {
        val main = File(src, "pro/cslauncher/app/ui/MainActivity.kt").readText()
        assertTrue(main.contains("Tab.entries.filter { it != Tab.PARTNERS && it != Tab.MANAGER }"))
        val headerButton = main.indexOf("val partnersSelected = tab == Tab.PARTNERS")
        assertTrue("Partners control must sit between downloads and the account bubble", headerButton > main.indexOf("DownloadWidget(vm, Modifier, maxWidth = 48.dp") && headerButton < main.indexOf("AccountBubble(vm, ui.activeAccount"))
        assertTrue("Partners is icon-only", !main.substring(headerButton, main.indexOf("AccountBubble(vm, ui.activeAccount", headerButton)).contains("Text(\"Partners\""))
        assertTrue(main.substring(headerButton).contains("tab = Tab.PARTNERS"))
        assertTrue(main.contains("Tab.PARTNERS -> PartnersScreen()"))
    }
}
