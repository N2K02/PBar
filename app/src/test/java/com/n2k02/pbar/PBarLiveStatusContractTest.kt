package com.n2k02.pbar

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PBarLiveStatusContractTest {
    private fun source(path: String): String =
        listOf(File(path), File("../$path")).first { it.isFile }.readText()

    @Test fun liveStatusDetailsAreAlwaysVisible() {
        val main = source("app/src/main/java/com/n2k02/pbar/MainActivity.kt")
        val card = main.substringAfter("title = \"Live status\"").substringBefore("Tab.STYLE -> {")
        assertFalse(main.contains("showTrackingDetails"))
        assertFalse(main.contains("Hide details"))
        assertFalse(main.contains("Text(\"Details\")"))
        assertTrue(card.contains("Tracking details"))
        assertTrue(card.contains("diagnosticSessionSummary"))
        assertTrue(card.contains("diagnosticNotificationSummary"))
        assertTrue(card.contains("Source app"))
    }

    @Test fun statusUsesColoredBadgesForStateAndListener() {
        val main = source("app/src/main/java/com/n2k02/pbar/MainActivity.kt")
        assertTrue(main.contains("PBarStatusBadge"))
        assertTrue(main.contains("N2K02DashboardTheme(coolDarkPalette = true)"))
        assertTrue(main.contains("N2K02DashboardMetricGrid("))
        assertTrue(main.contains("N2K02DashboardStatusChip("))
        assertTrue(main.contains("diagnosticSessionCount.toString()"))
        assertTrue(main.contains("N2K02DashboardAction(text = \"Refresh status\", onClick = { recheckSignalStatus() })"))
        assertTrue(main.contains("\"LIVE\""))
        assertTrue(main.contains("\"IDLE\""))
        assertTrue(main.contains("LISTENER CONNECTED"))
        assertTrue(main.contains("LISTENER DISCONNECTED"))
        assertTrue(main.contains("LinearProgressIndicator("))
    }

    @Test fun settingsGroupsKeepActualNavigationAndControls() {
        val main = source("app/src/main/java/com/n2k02/pbar/MainActivity.kt")
        for (title in listOf("General", "App", "Live preview", "Layout & position", "Colour", "Bar finish", "Tracking sources", "Screen behaviour", "Appearance", "Access")) {
            assertTrue(main.contains("N2K02SettingsGroup(title = \"$title\")"))
        }
        assertTrue(main.contains("N2K02SettingsToggleRow(title = \"Find apps automatically\""))
        assertTrue(main.contains("N2K02SettingsToggleRow(title = \"Track progress\""))
        assertTrue(main.contains("N2K02DashboardSearchField("))
        assertTrue(main.contains("N2K02SettingsDivider()"))
        assertTrue(main.contains("Settings.ACTION_MANAGE_OVERLAY_PERMISSION"))
        assertTrue(main.contains("Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
    }

    @Test fun sharedDashboardUsesVerifiedThemeArtifact() {
        val gradle = listOf(File("app/build.gradle.kts"), File("build.gradle.kts"))
            .first { it.isFile }.readText()
        assertTrue(gradle.contains("0.1.0-exp-8e62557f2b5e"))
        assertTrue(gradle.contains("strictly(themeVersion)"))
        assertTrue(gradle.contains("75527b5f2e38dcea91fc9bb488ff1ae804a4cbf4864c128f920ca1780a99060f"))
        assertTrue(gradle.contains("Triple(\"theme\", themeVersion, verifiedThemeSha256)"))
    }
    @Test fun appChromeUsesSharedDarkRolesAndKeepsUserProgressPreview() {
        val main = source("app/src/main/java/com/n2k02/pbar/MainActivity.kt")
        assertTrue(main.contains("containerColor = MaterialTheme.colorScheme.background"))
        assertTrue(main.contains("scrolledContainerColor = MaterialTheme.colorScheme.surface"))
        assertTrue(main.contains("NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp)"))
        assertTrue(main.contains("if (neutralDark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.secondaryContainer"))
        assertTrue(main.contains(".background(colour.copy(alpha = opacity / 100f), lineShape)"))
    }
}
