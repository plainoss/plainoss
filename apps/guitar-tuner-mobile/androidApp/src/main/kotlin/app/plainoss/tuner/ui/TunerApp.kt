package app.plainoss.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plainoss.tuner.music.Tunings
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

    val haptics = LocalHapticFeedback.current
    LaunchedEffect(store) {
        store.effects.collect { effect ->
            when (effect) {
                is TunerUiEffect.TriggerLockFeedback -> {
                    if (effect.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
                TunerUiEffect.RequestMicPermission -> onRequestMic()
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
                state.screen == TunerRoute.Tuner
            LaunchedEffect(listening) {
                store.dispatch(if (listening) TunerUiAction.StartListening else TunerUiAction.StopListening)
            }
            DisposableEffect(store) {
                onDispose {
                    store.dispatch(TunerUiAction.StopListening)
                }
            }

            when (state.screen) {
                TunerRoute.Settings -> SettingsScreen(
                    settings = state.settings,
                    onAction = store::dispatch,
                    onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                )
                TunerRoute.Reference -> ReferenceScreen(
                    tuning = state.tuning,
                    naming = state.settings.naming,
                    onPlay = { store.dispatch(TunerUiAction.PlayReference(it)) },
                    showUseMic = mic != MicAccess.Granted,
                    onUseMic = { if (mic == MicAccess.Blocked) onOpenSystemSettings() else onRequestMic() },
                    onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                )
                TunerRoute.CustomTuning -> {
                    val requestedInstrument = state.customTuningInstrument
                    val base = if (requestedInstrument != null && requestedInstrument != state.tuning.instrument) {
                        Tunings.presets(requestedInstrument).firstOrNull() ?: state.tuning
                    } else {
                        state.tuning
                    }
                    CustomTuningScreen(
                        base = base,
                        naming = state.settings.naming,
                        onPlay = { store.dispatch(TunerUiAction.PlayNote(it)) },
                        onSave = {
                            store.dispatch(TunerUiAction.SaveCustomTuning(it))
                            store.dispatch(TunerUiAction.NavigateBack)
                        },
                        onBack = { store.dispatch(TunerUiAction.NavigateBack) },
                    )
                }
                TunerRoute.Tuner -> TunerScreen(
                    state = state,
                    mic = mic,
                    onAction = store::dispatch,
                    onRequestMic = onRequestMic,
                    onOpenSystemSettings = onOpenSystemSettings,
                )
            }
        }
    }
}
