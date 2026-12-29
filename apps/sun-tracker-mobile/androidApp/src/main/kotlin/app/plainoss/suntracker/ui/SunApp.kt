package app.plainoss.suntracker.ui

import app.plainoss.suntracker.R

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.annotation.StringRes
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.plainoss.suntracker.AppUiState
import app.plainoss.suntracker.LocatingStatus
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.data.MapStyle
import app.plainoss.suntracker.ui.ar.ArScreen
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.platform.LocalSunPlatform
import app.plainoss.suntracker.ui.components.isLandscape
import app.plainoss.suntracker.ui.i18n.ApplyFormatLabels
import app.plainoss.suntracker.ui.map.LocationSearchSheet
import app.plainoss.suntracker.ui.map.MapScreen
import app.plainoss.suntracker.ui.map.MapStyles
import app.plainoss.suntracker.ui.sky.SkyScreen
import app.plainoss.suntracker.ui.theme.LocalSunExtras

enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    Sky(R.string.tab_sky, AppIcons.Sun),
    Map(R.string.tab_map, AppIcons.Map),
    Ar(R.string.tab_ar, AppIcons.Camera),
}

/**
 * Hosts the four tabs. Each screen receives the shared [AppUiState] and the same
 * [SunUiActions], so time, date, place and pole height carry across tabs.
 */
@Composable
fun SunApp(
    ui: AppUiState,
    actions: SunUiActions,
    onRequestLocationPermission: () -> Unit,
    onDismissLocatingStatus: () -> Unit,
) {
    ApplyFormatLabels()
    var tab by rememberSaveable { mutableStateOf(Tab.Sky) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val openSearch = { searching = true }

    BackHandler(enabled = tab != Tab.Sky && !searching) { tab = Tab.Sky }

    // Sky sets its icons from the sky colour, Map from its base map; AR is always dark.
    val platform = LocalSunPlatform.current
    val darkTheme = LocalSunExtras.current.isDark
    if (tab != Tab.Sky) {
        platform.StatusBarIcons(
            darkBehind = when (tab) {
                // Without a base map the tab shows a plain themed note, whatever style was saved.
                Tab.Map -> if (platform.map != null) {
                    MapStyles.resolve(ui.mapStyle) in setOf(MapStyle.Dark, MapStyle.Satellite)
                } else {
                    darkTheme
                }
                Tab.Ar -> true
                Tab.Sky -> darkTheme
            },
        )
    }

    val locationPermissionMissing = stringResource(R.string.place_location_permission_missing)
    val openSettingsLabel = stringResource(R.string.ar_camera_open_settings)
    val locationDisabled = stringResource(R.string.app_location_disabled)
    val locationUnavailable = stringResource(R.string.app_location_unavailable)
    LaunchedEffect(ui.locating) {
        when (ui.locating) {
            LocatingStatus.PermissionMissing -> {
                val result = snackbar.showSnackbar(locationPermissionMissing, actionLabel = openSettingsLabel)
                if (result == SnackbarResult.ActionPerformed) platform.camera.openAppSettings()
                onDismissLocatingStatus()
            }
            LocatingStatus.Disabled -> {
                snackbar.showSnackbar(locationDisabled)
                onDismissLocatingStatus()
            }
            LocatingStatus.Unavailable -> {
                snackbar.showSnackbar(locationUnavailable)
                onDismissLocatingStatus()
            }
            LocatingStatus.Locating, LocatingStatus.Idle -> Unit
        }
    }

    // Until saved settings load (a few milliseconds), show only the background so the fallback
    // place does not flash before the user's own place.
    if (!ui.ready) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }

    // Landscape phones are short: tabs move to a side rail so screens keep their height.
    val landscape = isLandscape()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!landscape) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(stringResource(t.label)) },
                            modifier = Modifier.testTag("tab_${t.name}"),
                        )
                    }
                }
            }
        },
    ) { insets ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(bottom = insets.calculateBottomPadding())
                .consumeWindowInsets(PaddingValues(bottom = insets.calculateBottomPadding())),
        ) {
            if (landscape) {
                NavigationRail {
                    Spacer(Modifier.weight(1f))
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(stringResource(t.label)) },
                            modifier = Modifier.testTag("tab_${t.name}"),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            // Screens draw edge to edge under the status bar and handle the top inset themselves.
            Box(Modifier.weight(1f).fillMaxSize()) {
                AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { current ->
                    CompositionLocalProvider(
                        app.plainoss.suntracker.platform.LocalApplyStatusBar provides (current == tab),
                    ) {
                        when (current) {
                            Tab.Sky -> SkyScreen(ui, actions, onOpenSearch = openSearch, onRequestLocationPermission = onRequestLocationPermission)
                            Tab.Map -> MapScreen(ui, actions, onOpenSearch = openSearch, onRequestLocationPermission = onRequestLocationPermission)
                            Tab.Ar -> ArScreen(ui, actions)
                        }
                    }
                }
            }
        }
    }

    if (searching) {
        LocationSearchSheet(
            ui = ui,
            actions = actions,
            onRequestLocationPermission = onRequestLocationPermission,
            onDismiss = { searching = false },
        )
    }
}
