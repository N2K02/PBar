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

    @Test fun sharedDashboardUsesVerifiedThemeArtifact() {
        val gradle = listOf(File("app/build.gradle.kts"), File("build.gradle.kts"))
            .first { it.isFile }.readText()
        assertTrue(gradle.contains("0.1.0-exp-05d6fd1ad0ba"))
        assertTrue(gradle.contains("strictly(themeVersion)"))
        assertTrue(gradle.contains("f49514f8d1e2e0577afd8ff29dd0026645ccf683a47d8cf51ed0befb343c660a"))
        assertTrue(gradle.contains("Triple(\"theme\", themeVersion, verifiedThemeSha256)"))
    }
}
