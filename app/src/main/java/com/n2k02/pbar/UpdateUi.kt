package com.n2k02.pbar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier

/** Dedicated update page; the title is supplied by the app's top app bar. */
@Composable
fun UpdatesPage(modifier: Modifier = Modifier) {
    val experimental by LiveUpdater.experimentalEnabled.collectAsState()
    // Host Settings owns vertical scroll and the top bar.
    dev.n2k02.updater.N2K02UpdateScreen(
        controller = LiveUpdater.controller,
        installGuard = LiveUpdater.installGuard,
        modifier = modifier,
        experimentalEnabled = experimental,
        onExperimentalEnabledChange = LiveUpdater::setExperimentalEnabled,
    )
}
