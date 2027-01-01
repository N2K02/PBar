package com.n2k02.pbar

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protect the mRadio-inspired Settings grouping while retaining app-specific pages. */
class SettingsConsistencyContractTest {
    @Test fun settingsRowsAndUpdatesFollowConsistentOrder() {
        val relative = "app/src/main/java/com/n2k02/pbar/MainActivity.kt"
        val source = listOf(File(relative), File("../$relative"))
            .firstOrNull { it.isFile }?.readText() ?: error("Missing $relative")
        val menu = source.substringAfter("SettingsPage.MAIN -> {", "")
        assertTrue("Settings section missing", menu.isNotBlank())
        assertFalse("The header already names the page", menu.contains("Make PBar your own"))
        assertTrue("Settings menu item is missing", menu.contains("N2K02SettingsRow(title = \"Appearance\""))
        assertTrue("Updates or diagnostic footer missing", menu.contains("N2K02SettingsRow(title = \"About & updates\""))
        val divider = menu.indexOf("N2K02SettingsGroup(title = \"App\")")
        val update = menu.indexOf("N2K02SettingsRow(title = \"About & updates\"")
        assertTrue("App group contains update link separate from general settings", divider >= 0 && update > divider)
    }
}
