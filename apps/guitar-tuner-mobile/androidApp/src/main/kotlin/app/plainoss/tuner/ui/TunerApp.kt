package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.tuner.state.MicAccess
import app.plainoss.tuner.state.TunerRoute
import app.plainoss.tuner.state.TunerStore
import app.plainoss.tuner.state.TunerUiAction
import app.plainoss.tuner.state.TunerUiEffect
import app.plainoss.tuner.ui.theme.LocalTunerColors
import app.plainoss.tuner.ui.theme.TunerTheme

/**
 * Pure Jetpack Compose + Material 3 root UI for Plain Tuner on Android, driven by [TunerStore].
 */
@Composable
fun TunerApp(
    store: TunerStore,
    mic: MicAccess,
    foreground: Boolean,
    onRequestMic: () -> Unit,
    onOpenSystemSettings: () -> Unit,
) {
    val state by store.state.collectAsStateWithLifecycle()
    var micRefused by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableStateOf(false) }

    // A refusal after asking shows the explanation screen instead of the tuner.
    LaunchedEffect(mic) {
        if (mic == MicAccess.Granted) micRefused = false
        else if (requested) micRefused = true
    }
    val askMic = {
        requested = true
        onRequestMic()
    }

    val haptics = LocalHapticFeedback.current
    LaunchedEffect(store) {
        store.effects.collect { effect ->
            when (effect) {
                is TunerUiEffect.TriggerLockFeedback -> {
                    if (effect.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
                TunerUiEffect.RequestMicPermission -> askMic()
                TunerUiEffect.OpenSystemSettings -> onOpenSystemSettings()
            }
        }
    }

    TunerTheme(state.settings.theme) {
        val colors = LocalTunerColors.current
        Box(Modifier.fillMaxSize().background(colors.background)) {
            if (!state.loaded) return@Box
            val listening = foreground &&
                mic == MicAccess.Granted &&
                state.screen == TunerRoute.Tuner &&
                state.settings.onboarded
            LaunchedEffect(listening) {
                store.dispatch(if (listening) TunerUiAction.StartListening else TunerUiAction.StopListening)
            }

            when {
                !state.settings.onboarded -> WelcomeScreen(
                    onStart = {
                        store.dispatch(TunerUiAction.CompleteOnboarding)
                        if (mic != MicAccess.Granted) askMic()
                    },
                )
                state.screen == TunerRoute.Settings -> SettingsScreen(
                    settings = state.settings,
                    onAction = store::dispatch,
                    onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                )
                state.screen == TunerRoute.Reference -> ReferenceScreen(
                    tuning = state.tuning,
                    naming = state.settings.naming,
                    onPlay = { store.dispatch(TunerUiAction.PlayReference(it)) },
                    showUseMic = mic != MicAccess.Granted,
                    onUseMic = { if (mic == MicAccess.Blocked) onOpenSystemSettings() else askMic() },
                    onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                )
                state.screen == TunerRoute.CustomTuning -> CustomTuningScreen(
                    base = state.tuning,
                    naming = state.settings.naming,
                    onPlay = { store.dispatch(TunerUiAction.PlayNote(it)) },
                    onSave = {
                        store.dispatch(TunerUiAction.SaveCustomTuning(it))
                        store.dispatch(TunerUiAction.NavigateBack)
                    },
                    onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                )
                mic != MicAccess.Granted && (micRefused || mic == MicAccess.Blocked) -> MicScreen(
                    blocked = mic == MicAccess.Blocked,
                    onAllow = { if (mic == MicAccess.Blocked) onOpenSystemSettings() else askMic() },
                    onByEar = { store.dispatch(TunerUiAction.NavigateTo(TunerRoute.Reference)) },
                )
                else -> TunerScreen(
                    state = state,
                    micGranted = mic == MicAccess.Granted,
                    onAction = store::dispatch,
                    onRequestMic = askMic,
                )
            }
        }
    }
}
