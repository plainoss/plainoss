package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.plainoss.tuner.state.TunerController
import app.plainoss.tuner.ui.theme.LocalTunerColors
import app.plainoss.tuner.ui.theme.TunerTheme

/** Microphone permission as the platform reports it. */
enum class MicAccess {
    /** Not asked yet, or asked before and the system can ask again. */
    CanAsk,
    Granted,
    /** Refused permanently; only system settings can change it. */
    Blocked,
}

enum class Screen { Tuner, Settings, CustomTuning, Reference }

/** One-level navigation: the tuner is home, every other screen returns to it. */
@Stable
class TunerNav(initial: Screen = Screen.Tuner, private var returnTo: Screen = Screen.Tuner) {
    var screen by mutableStateOf(initial)
        private set

    fun open(target: Screen) {
        returnTo = if (target == Screen.Reference && screen != Screen.Tuner) screen else Screen.Tuner
        screen = target
    }

    /** Returns false when already at the tuner (the platform should then leave the app). */
    fun back(): Boolean {
        if (screen == Screen.Tuner) return false
        screen = if (screen == Screen.Reference) returnTo.also { returnTo = Screen.Tuner } else Screen.Tuner
        return true
    }

    val canGoBack: Boolean get() = screen != Screen.Tuner

    internal val returnToName: String get() = returnTo.name
}

/**
 * The whole app UI, shared by Android and iOS. The platform passes the controller, the current
 * microphone permission, whether the app is in the foreground, and how to ask for permission.
 */
@Composable
fun TunerApp(
    controller: TunerController,
    mic: MicAccess,
    foreground: Boolean,
    nav: TunerNav,
    onRequestMic: () -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val settings by controller.settings.collectAsState()
    val state by controller.state.collectAsState()
    val loaded by controller.loaded.collectAsState()
    val problem by controller.problem.collectAsState()
    val custom by controller.customTunings.collectAsState()
    var micRefused by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }

    // A refusal after asking shows the explanation screen instead of the tuner.
    LaunchedEffect(mic) {
        if (mic == MicAccess.Granted) micRefused = false
        else if (requested) micRefused = true
    }
    val askMic = { requested = true; onRequestMic() }

    TunerTheme(settings.theme) {
        val colors = LocalTunerColors.current
        Box(Modifier.fillMaxSize().background(colors.background)) {
            if (!loaded) return@Box
            val listening = foreground && mic == MicAccess.Granted && nav.screen == Screen.Tuner && settings.onboarded
            LaunchedEffect(listening) {
                if (listening) controller.startListening() else controller.stopListening()
            }
            val haptics = LocalHapticFeedback.current
            val lockCount = state.lockCount
            // Saveable so recreating the activity (rotation, theme) does not repeat the feedback.
            var handledLocks by rememberSaveable { mutableStateOf(lockCount) }
            LaunchedEffect(lockCount) {
                if (lockCount > handledLocks) {
                    if (settings.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    controller.playLockSound()
                }
                handledLocks = lockCount
            }
            when {
                !settings.onboarded -> WelcomeScreen(onStart = {
                    controller.updateSettings { it.copy(onboarded = true) }
                    if (mic != MicAccess.Granted) askMic()
                })
                nav.screen == Screen.Settings -> SettingsScreen(settings, controller::updateSettings, onBack = { nav.back() })
                nav.screen == Screen.Reference -> ReferenceScreen(
                    state.tuning, settings.naming, controller::playReference,
                    showUseMic = mic != MicAccess.Granted,
                    onUseMic = { if (mic == MicAccess.Blocked) onOpenSystemSettings() else askMic() },
                    onBack = { nav.back() },
                )
                nav.screen == Screen.CustomTuning -> CustomTuningScreen(
                    base = state.tuning, naming = settings.naming, a4 = settings.a4,
                    onPlay = controller::playNote,
                    onSave = { controller.saveCustomTuning(it); nav.back() },
                    onBack = { nav.back() },
                )
                mic != MicAccess.Granted && (micRefused || mic == MicAccess.Blocked) -> MicScreen(
                    blocked = mic == MicAccess.Blocked,
                    onAllow = { if (mic == MicAccess.Blocked) onOpenSystemSettings() else askMic() },
                    onByEar = { nav.open(Screen.Reference) },
                )
                else -> TunerScreen(
                    controller = controller, state = state, settings = settings, custom = custom,
                    problem = problem, micGranted = mic == MicAccess.Granted,
                    onRequestMic = askMic,
                    onOpenSettings = { nav.open(Screen.Settings) },
                    onOpenReference = { nav.open(Screen.Reference) },
                    onNewCustom = { nav.open(Screen.CustomTuning) },
                )
            }
        }
    }
}

/** Survives activity recreation and process death, so rotating in Settings stays in Settings. */
@Composable
fun rememberTunerNav(): TunerNav = rememberSaveable(
    saver = listSaver(
        save = { listOf(it.screen.name, it.returnToName) },
        restore = { TunerNav(Screen.valueOf(it[0]), Screen.valueOf(it[1])) },
    ),
) { TunerNav() }
