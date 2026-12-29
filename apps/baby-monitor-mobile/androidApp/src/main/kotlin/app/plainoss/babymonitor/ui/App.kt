package app.plainoss.babymonitor.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.AppState
import app.plainoss.babymonitor.session.PhoneMode
import androidx.compose.runtime.rememberCoroutineScope
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.ask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screens outside a running session. */
sealed interface Route {
    /** Baby phone or parent phone. */
    data object Mode : Route
    data object NurserySetup : Route
    data object NurseryPair : Route
    data object ParentScan : Route
    data object ParentCode : Route
    data object NurseryHome : Route
    data object ParentHome : Route
    data object Settings : Route
}

/** A tiny back stack; the platform's back gesture pops it. */
class Nav(start: List<Route>) {
    val stack = mutableStateListOf(*start.toTypedArray())
    val top: Route get() = stack.last()
    fun go(route: Route) { stack += route }
    fun replaceAll(routes: List<Route>) { stack.clear(); stack += routes }
    /** Swaps the top screen, so Back skips it (e.g. a finished permission step). */
    fun replaceTop(route: Route) { stack[stack.lastIndex] = route }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

/**
 * The screens under the mode screen for [mode]: its start screen, or pairing first when that mode has nothing paired
 * yet. Every launch opens on the mode screen itself.
 */
fun modeStack(mode: PhoneMode, app: AppState): List<Route> = when (mode) {
    PhoneMode.BABY -> listOf(Route.Mode, if (app.pairings.nursery == null) Route.NurserySetup else Route.NurseryHome)
    PhoneMode.PARENT -> listOf(Route.Mode, if (app.pairings.parents.isEmpty()) Route.ParentScan else Route.ParentHome)
}

/** Root of the shared UI. */
@Composable
fun BabyMonitorApp(controller: AppController, views: PlatformViews) {
    val app by controller.state.collectAsState()
    // Always the choice first: nothing starts by itself (a session already running shows instead, below).
    val nav = remember { Nav(listOf(Route.Mode)) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(androidx.compose.ui.text.intl.Locale.current) {
        withContext(Dispatchers.IO) { LocalizedAlertStrings.load(context) }
    }
    val running = app.nursery != null || app.parent != null

    val link by controller.pairingLink.collectAsState()

    // Pairings gone (forgotten, unpaired by the other phone or from Settings): back to pairing for this mode.
    val pairedRoutes = setOf(Route.NurseryHome, Route.ParentHome, Route.Settings)
    LaunchedEffect(app.hydrated, app.mode, app.pairings.nursery == null, app.pairings.parents.isEmpty()) {
        if (!app.hydrated) return@LaunchedEffect
        val mode = app.mode ?: return@LaunchedEffect
        val target = modeStack(mode, app)
        if (nav.top in pairedRoutes && target.last() != nav.top) {
            val missingPairing = when (mode) {
                PhoneMode.BABY -> app.pairings.nursery == null
                PhoneMode.PARENT -> app.pairings.parents.isEmpty()
            }
            if (missingPairing) nav.replaceAll(target)
        }
    }

    // Once a session runs, stopping it comes back to the mode's start screen (where a stopped parent gets the
    // offer to stop the baby phone too), not to the pairing screen it may have been started from.
    LaunchedEffect(running) {
        val mode = app.mode
        if (running && mode != null) nav.replaceAll(modeStack(mode, app))
    }

    // Option B post-pairing banners (dismissible, shown directly on the active screen instead of interstitials).
    var showCameraCheckBanner by remember { mutableStateOf(false) }
    var renameBannerRoomId by remember { mutableStateOf<String?>(null) }
    var notificationPrompted by remember { mutableStateOf(false) }

    // Deferred notification permission (Parent): only after a room is paired and the user enters ParentHome / ParentSession.
    LaunchedEffect(nav.top, app.pairings.parents.isNotEmpty(), app.parent != null) {
        val onParentActive = (nav.top == Route.ParentHome || app.parent != null) && app.pairings.parents.isNotEmpty()
        if (onParentActive && !notificationPrompted) {
            notificationPrompted = true
            val perms = controller.platform.permissions
            if (!perms.has(Permission.NOTIFICATIONS)) perms.ask(Permission.NOTIFICATIONS)
        }
    }

    // Sent to the start screen with a baby phone (a session that found it not listening ended) while the mode screen
    // shows, as after the system restarted a session with no screen open: the start screen says what happened.
    LaunchedEffect(app.homePick) {
        if (app.homePick != null && !running && app.mode == PhoneMode.PARENT && nav.top == Route.Mode) nav.replaceAll(modeStack(PhoneMode.PARENT, app))
    }

    // Opened from a scanned pairing link: go straight to pairing this phone as a parent phone (one more baby phone).
    LaunchedEffect(link, running) {
        if (link != null && !running && nav.top != Route.ParentScan) {
            controller.setMode(PhoneMode.PARENT)
            nav.replaceAll(listOf(Route.Mode, Route.ParentScan))
        }
    }

    // Night colours: the parent's monitor at night, or always if the user chose so.
    var now by remember { mutableLongStateOf(controller.platform.device.nowMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = controller.platform.device.nowMs()
        }
    }
    val nightSetting = app.settings.nightMode
    val clock = controller.platform.device.nowMs()
    val night = when {
        // The moon button on the monitor wins until the next morning.
        app.parent != null && clock < app.settings.nightOverrideUntil -> app.settings.nightOverride
        nightSetting == "on" -> app.parent != null
        nightSetting == "off" -> false
        else -> app.parent != null && isNightHour(now)
    }

    val scope = rememberCoroutineScope()

    fun chooseMode(mode: PhoneMode) {
        if (controller.state.value.hydrated) {
            controller.setMode(mode)
            nav.replaceAll(modeStack(mode, controller.state.value))
        } else {
            scope.launch {
                controller.awaitHydrated()
                controller.setMode(mode)
                nav.replaceAll(modeStack(mode, controller.state.value))
            }
        }
    }

    /** "Start again" on the note about a session that ended without a Stop. */
    fun startAgain() {
        val last = app.interrupted ?: return
        controller.dismissInterrupted()
        chooseMode(last.mode)
        when (last.mode) {
            PhoneMode.BABY -> scope.launch {
                val perms = controller.platform.permissions
                if (!perms.has(Permission.MICROPHONE)) perms.ask(Permission.MICROPHONE)
                controller.startNursery()
            }
            // The start screen with that baby phone: Start once it listens, as always.
            PhoneMode.PARENT -> controller.pickBabyPhone(last.roomId)
        }
    }

    BmTheme(if (night) Horizon else Moonlight) {
        BackHandlerCompat(enabled = !running && nav.stack.size > 1) { nav.back() }
        Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
            val nursery = app.nursery
            val parent = app.parent
            when {
                nursery != null -> NurserySessionScreen(
                    controller, nursery, views,
                    showCameraCheckBanner = showCameraCheckBanner,
                    onDismissCameraCheckBanner = { showCameraCheckBanner = false },
                )
                parent != null -> ParentSessionScreen(
                    controller, parent, views,
                    renameBannerRoomId = renameBannerRoomId,
                    onDismissRenameBanner = { renameBannerRoomId = null },
                )
                else -> AnimatedContent(nav.top, transitionSpec = { fadeIn() togetherWith fadeOut() }) { route ->
                    when (route) {
                        Route.Mode -> ModeScreen(
                            onBaby = { chooseMode(PhoneMode.BABY) },
                            onParent = { chooseMode(PhoneMode.PARENT) },
                            hasBabyPairing = app.pairings.nursery != null,
                            hasParentPairing = app.pairings.parents.isNotEmpty(),
                            onResumeBaby = {
                                scope.launch {
                                    if (!controller.state.value.hydrated) controller.awaitHydrated()
                                    controller.setMode(PhoneMode.BABY)
                                    if (controller.state.value.pairings.nursery == null) {
                                        nav.replaceAll(modeStack(PhoneMode.BABY, controller.state.value))
                                        return@launch
                                    }
                                    val perms = controller.platform.permissions
                                    if (!perms.has(Permission.MICROPHONE)) {
                                        nav.replaceAll(listOf(Route.Mode, Route.NurserySetup))
                                    } else {
                                        controller.startNursery()
                                    }
                                }
                            },
                            onResumeParent = { chooseMode(PhoneMode.PARENT) },
                            interrupted = app.interrupted, now = now,
                            onStartAgain = ::startAgain, onDismissInterrupted = controller::dismissInterrupted,
                        )
                        Route.NurserySetup -> NurserySetupScreen(
                            controller,
                            onDone = {
                                if (controller.state.value.pairings.nursery != null) {
                                    nav.replaceTop(Route.NurseryHome)
                                    controller.startNursery()
                                } else {
                                    nav.replaceTop(Route.NurseryPair)
                                }
                            },
                            onBack = { nav.back() },
                        )
                        Route.NurseryPair -> NurseryPairScreen(
                            controller,
                            onPaired = { _ ->
                                showCameraCheckBanner = true
                                controller.startNursery()
                            },
                            onBack = { nav.back() },
                        )
                        Route.ParentScan -> ParentScanScreen(
                            controller, views,
                            onTypeCode = { nav.go(Route.ParentCode) },
                            onPaired = { roomId ->
                                controller.pickBabyPhone(roomId)
                                renameBannerRoomId = roomId
                                nav.replaceAll(modeStack(PhoneMode.PARENT, controller.state.value))
                            },
                            onBack = { nav.back() },
                        )
                        Route.ParentCode -> ParentCodeScreen(
                            controller,
                            onScan = { nav.back() },
                            onPaired = { roomId ->
                                controller.pickBabyPhone(roomId)
                                renameBannerRoomId = roomId
                                nav.replaceAll(modeStack(PhoneMode.PARENT, controller.state.value))
                            },
                        )
                        Route.NurseryHome -> NurseryHomeScreen(
                            controller, views,
                            onBack = { nav.back() },
                            onSettings = { nav.go(Route.Settings) },
                            onAddPhone = { nav.go(Route.NurseryPair) },
                        )
                        Route.ParentHome -> ParentHomeScreen(
                            controller,
                            onBack = { nav.back() },
                            onSettings = { nav.go(Route.Settings) },
                            onAdd = { nav.go(Route.ParentScan) },
                            renameBannerRoomId = renameBannerRoomId,
                            onDismissRenameBanner = { renameBannerRoomId = null },
                        )
                        Route.Settings -> SettingsScreen(
                            controller, onBack = { nav.back() },
                            onAddBabyPhone = { nav.go(Route.ParentScan) },
                            onAddParentPhone = { nav.go(Route.NurseryPair) },
                        )
                    }
                }
            }
        }
    }
}
