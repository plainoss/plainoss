package app.plainoss.babymonitor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.plainoss.babymonitor.platform.Permission
import app.plainoss.babymonitor.platform.ask
import app.plainoss.babymonitor.session.AppController
import app.plainoss.babymonitor.session.AppRoute
import app.plainoss.babymonitor.session.PhoneMode
import app.plainoss.babymonitor.session.modeStack
import app.plainoss.foundation.compose.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A tiny back stack; the platform's back gesture pops it. */
class Nav(start: List<AppRoute>) {
    val stack = mutableStateListOf(*start.toTypedArray())
    val top: AppRoute get() = stack.last()
    fun go(route: AppRoute) { stack += route }
    fun replaceAll(routes: List<AppRoute>) { stack.clear(); stack += routes }
    /** Swaps the top screen, so Back skips it (e.g. a finished permission step). */
    fun replaceTop(route: AppRoute) { stack[stack.lastIndex] = route }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
}

/** Root of the Android Compose UI. */
@Composable
fun BabyMonitorApp(controller: AppController, views: PlatformViews) {
    val app by controller.state.collectAsState()
    // Always the choice first: nothing starts by itself (a session already running shows instead, below).
    val nav = remember { Nav(listOf(AppRoute.Mode)) }
    val running = app.nursery != null || app.parent != null

    // Pairings gone (forgotten, unpaired by the other phone): back to pairing for this mode.
    val homes = setOf(AppRoute.NurseryHome, AppRoute.ParentHome)
    LaunchedEffect(app.mode, app.pairings.nursery == null, app.pairings.parents.isEmpty()) {
        val mode = app.mode ?: return@LaunchedEffect
        if (nav.top in homes && modeStack(mode, app).last() != nav.top) nav.replaceAll(modeStack(mode, app))
    }

    // Once a session runs, stopping it comes back to the mode's start screen (where a stopped parent gets the
    // offer to stop the baby phone too), not to the pairing screen it may have been started from.
    LaunchedEffect(running) {
        val mode = app.mode
        if (running && mode != null) nav.replaceAll(modeStack(mode, app))
    }

    // Sent to the start screen with a baby phone (a session that found it not listening ended) while the mode screen
    // shows, as after the system restarted a session with no screen open: the start screen says what happened.
    LaunchedEffect(app.homePick) {
        if (app.homePick != null && !running && app.mode == PhoneMode.PARENT && nav.top == AppRoute.Mode) nav.replaceAll(modeStack(PhoneMode.PARENT, app))
    }

    // Opened from a scanned pairing link: go straight to pairing this phone as a parent phone (one more baby phone).
    val link by controller.pairingLink.collectAsState()
    LaunchedEffect(link, running) {
        if (link != null && !running && nav.top != AppRoute.ParentScan) {
            controller.setMode(PhoneMode.PARENT)
            nav.replaceAll(listOf(AppRoute.Mode, AppRoute.ParentScan))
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
    val night = isNightTheme(app, now)

    val scope = rememberCoroutineScope()

    fun chooseMode(mode: PhoneMode) {
        controller.setMode(mode)
        nav.replaceAll(modeStack(mode, controller.state.value))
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

    val reduced = rememberReducedMotion()
    BmTheme(if (night) Horizon else Moonlight) {
        BackHandler(enabled = !running && nav.stack.size > 1) { nav.back() }
        Box(Modifier.fillMaxSize().background(Bm.c.bg)) {
            val nursery = app.nursery
            val parent = app.parent
            when {
                nursery != null -> NurserySessionScreen(controller, nursery, views)
                parent != null -> ParentSessionScreen(controller, parent, views)
                else -> AnimatedContent(
                    nav.top,
                    transitionSpec = {
                        if (reduced) EnterTransition.None togetherWith ExitTransition.None
                        else fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                ) { route ->
                    when (route) {
                        AppRoute.Mode -> ModeScreen(
                            onBaby = { chooseMode(PhoneMode.BABY) }, onParent = { chooseMode(PhoneMode.PARENT) },
                            interrupted = app.interrupted, now = now,
                            onStartAgain = ::startAgain, onDismissInterrupted = controller::dismissInterrupted,
                        )
                        AppRoute.NurserySetup, AppRoute.NurseryPair -> NurseryPairScreen(
                            controller,
                            onPaired = { name -> nav.replaceAll(listOf(AppRoute.Mode, AppRoute.NurseryHome, AppRoute.NurseryPaired(name))) },
                            onBack = { nav.back() },
                        )
                        is AppRoute.NurseryPaired -> NurseryPairedScreen(controller, views, route.parentName, onStart = {
                            scope.launch {
                                val perms = controller.platform.permissions
                                if (!perms.has(Permission.MICROPHONE)) perms.ask(Permission.MICROPHONE)
                                controller.startNursery()
                            }
                        })
                        AppRoute.ParentScan -> ParentScanScreen(
                            controller, views,
                            onTypeCode = { nav.go(AppRoute.ParentCode) },
                            onPaired = { roomId -> nav.replaceAll(listOf(AppRoute.Mode, AppRoute.ParentHome, AppRoute.ParentPaired(roomId))) },
                            onBack = { nav.back() },
                        )
                        AppRoute.ParentCode -> ParentCodeScreen(
                            controller,
                            onScan = { nav.back() },
                            onPaired = { roomId -> nav.replaceAll(listOf(AppRoute.Mode, AppRoute.ParentHome, AppRoute.ParentPaired(roomId))) },
                        )
                        is AppRoute.ParentPaired -> ParentPairedScreen(controller, route.roomId, onDone = { nav.replaceAll(modeStack(PhoneMode.PARENT, controller.state.value)) })
                        AppRoute.NurseryHome -> NurseryHomeScreen(
                            controller, views,
                            onBack = { nav.back() },
                            onSettings = { nav.go(AppRoute.Settings) },
                            onAddPhone = { nav.go(AppRoute.NurseryPair) },
                        )
                        AppRoute.ParentHome -> ParentHomeScreen(
                            controller,
                            onBack = { nav.back() },
                            onSettings = { nav.go(AppRoute.Settings) },
                            onAdd = { nav.go(AppRoute.ParentScan) },
                        )
                        AppRoute.Settings -> SettingsScreen(
                            controller, onBack = { nav.back() },
                            onAddBabyPhone = { nav.go(AppRoute.ParentScan) },
                            onAddParentPhone = { nav.go(AppRoute.NurseryPair) },
                        )
                    }
                }
            }
        }
    }
}
