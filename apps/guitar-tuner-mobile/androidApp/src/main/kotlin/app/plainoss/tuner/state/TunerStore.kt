package app.plainoss.tuner.state

import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.NoteNaming
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

sealed interface TunerUiAction {
    data object StartListening : TunerUiAction
    data object StopListening : TunerUiAction
    data object CompleteOnboarding : TunerUiAction
    data class SelectTuning(val id: String) : TunerUiAction
    data class SetMode(val mode: DetectMode) : TunerUiAction
    data class SelectString(val index: Int) : TunerUiAction
    data object TuneAgain : TunerUiAction
    data class PlayReference(val index: Int) : TunerUiAction
    data class PlayNote(val midi: Int) : TunerUiAction
    data object StopTone : TunerUiAction
    data class SaveCustomTuning(val tuning: Tuning) : TunerUiAction
    data class DeleteCustomTuning(val id: String) : TunerUiAction
    data class RestoreCustomTuning(val tuning: Tuning, val select: Boolean) : TunerUiAction
    data class SetA4(val a4: Int) : TunerUiAction
    data class SetDisplayStyle(val style: DisplayStyle) : TunerUiAction
    data class SetTolerance(val toleranceCents: Int) : TunerUiAction
    data class SetAutoAdvance(val enabled: Boolean) : TunerUiAction
    data class SetHaptics(val enabled: Boolean) : TunerUiAction
    data class SetLockSound(val enabled: Boolean) : TunerUiAction
    data class SetKeepScreenOn(val enabled: Boolean) : TunerUiAction
    data class SetToneKind(val tone: ToneKind) : TunerUiAction
    data class SetNoteNaming(val naming: NoteNaming) : TunerUiAction
    data class SetLeftHanded(val enabled: Boolean) : TunerUiAction
    data class SetTheme(val theme: ThemeChoice) : TunerUiAction
    data class NavigateTo(val route: TunerRoute) : TunerUiAction
    data class OpenCustomTuning(val instrument: Instrument) : TunerUiAction
    data object NavigateBack : TunerUiAction
    data object RequestMicPermission : TunerUiAction
    data object OpenSystemSettings : TunerUiAction
}

sealed interface TunerUiEffect {
    data class TriggerLockFeedback(val haptics: Boolean) : TunerUiEffect
    data object RequestMicPermission : TunerUiEffect
    data object OpenSystemSettings : TunerUiEffect
}

private data class NavState(
    val current: TunerRoute = TunerRoute.Tuner,
    val returnTo: TunerRoute = TunerRoute.Tuner,
    val customInstrument: Instrument? = null,
)

/**
 * Shared MVI store wrapping [TunerController] for Android Compose and iOS SwiftUI (+ SKIE).
 * Exposes a single unified [TunerUiState] flow, one-level navigation, and lock-feedback effects.
 */
class TunerStore(
    val controller: TunerController,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : BaseStore<TunerUiState, TunerUiAction, TunerUiEffect>(
    initialState = TunerUiState(
        tuning = controller.state.value.tuning,
        reading = controller.state.value.reading,
        done = controller.state.value.done,
        selected = controller.state.value.selected,
        lockCount = controller.state.value.lockCount,
        history = controller.state.value.history,
        settings = controller.settings.value,
        customTunings = controller.customTunings.value,
        loaded = controller.loaded.value,
        problem = controller.problem.value,
    ),
    scope = scope,
) {
    private val navState = MutableStateFlow(NavState())
    private var handledLockCount = controller.state.value.lockCount
    private var lockBaselineInitialized = controller.loaded.value

    init {
        scope.launch {
            combine(
                controller.state,
                controller.settings,
                controller.customTunings,
                controller.loaded,
                controller.problem,
                navState,
            ) { values ->
                val engineState = values[0] as TunerUiState
                val settings = values[1] as TunerSettings
                @Suppress("UNCHECKED_CAST")
                val customTunings = values[2] as List<Tuning>
                val loaded = values[3] as Boolean
                val problem = values[4] as InputProblem
                val nav = values[5] as NavState
                engineState.copy(
                    settings = settings,
                    customTunings = customTunings,
                    loaded = loaded,
                    problem = problem,
                    screen = nav.current,
                    customTuningInstrument = nav.customInstrument,
                )
            }.collect { combined ->
                if (!lockBaselineInitialized && combined.loaded) {
                    lockBaselineInitialized = true
                    handledLockCount = combined.lockCount
                } else if (combined.lockCount > handledLockCount) {
                    handledLockCount = combined.lockCount
                    controller.playLockSound()
                    sendEffect(TunerUiEffect.TriggerLockFeedback(haptics = combined.settings.haptics))
                } else if (combined.lockCount < handledLockCount) {
                    handledLockCount = combined.lockCount
                }
                updateState { combined }
            }
        }
    }

    override fun handle(action: TunerUiAction) {
        when (action) {
            TunerUiAction.StartListening -> controller.startListening()
            TunerUiAction.StopListening -> controller.stopListening()
            TunerUiAction.CompleteOnboarding -> controller.updateSettings { it.copy(onboarded = true) }
            is TunerUiAction.SelectTuning -> controller.selectTuning(action.id)
            is TunerUiAction.SetMode -> controller.setMode(action.mode)
            is TunerUiAction.SelectString -> controller.selectString(action.index)
            TunerUiAction.TuneAgain -> controller.tuneAgain()
            is TunerUiAction.PlayReference -> controller.playReference(action.index)
            is TunerUiAction.PlayNote -> controller.playNote(action.midi)
            TunerUiAction.StopTone -> controller.stopTone()
            is TunerUiAction.SaveCustomTuning -> {
                val sanitizedName = TunerDisplayMath.sanitizeCustomTuningName(action.tuning.name).trim()
                val fixed = if (sanitizedName == action.tuning.name && sanitizedName.isNotEmpty()) {
                    action.tuning
                } else {
                    action.tuning.copy(name = sanitizedName.ifEmpty { "My tuning" })
                }
                controller.saveCustomTuning(fixed)
            }
            is TunerUiAction.DeleteCustomTuning -> controller.deleteCustomTuning(action.id)
            is TunerUiAction.RestoreCustomTuning -> controller.restoreCustomTuning(action.tuning, action.select)
            is TunerUiAction.SetA4 -> {
                val clamped = action.a4.coerceIn(Pitches.MIN_A4, Pitches.MAX_A4)
                controller.updateSettings { it.copy(a4 = clamped) }
            }
            is TunerUiAction.SetDisplayStyle -> controller.updateSettings { it.copy(style = action.style) }
            is TunerUiAction.SetTolerance -> {
                if (action.toleranceCents in TunerSettings.TOLERANCES) {
                    controller.updateSettings { it.copy(toleranceCents = action.toleranceCents) }
                }
            }
            is TunerUiAction.SetAutoAdvance -> controller.updateSettings { it.copy(autoAdvance = action.enabled) }
            is TunerUiAction.SetHaptics -> controller.updateSettings { it.copy(haptics = action.enabled) }
            is TunerUiAction.SetLockSound -> controller.updateSettings { it.copy(lockSound = action.enabled) }
            is TunerUiAction.SetKeepScreenOn -> controller.updateSettings { it.copy(keepScreenOn = action.enabled) }
            is TunerUiAction.SetToneKind -> controller.updateSettings { it.copy(tone = action.tone) }
            is TunerUiAction.SetNoteNaming -> controller.updateSettings { it.copy(naming = action.naming) }
            is TunerUiAction.SetLeftHanded -> controller.updateSettings { it.copy(leftHanded = action.enabled) }
            is TunerUiAction.SetTheme -> controller.updateSettings { it.copy(theme = action.theme) }
            is TunerUiAction.NavigateTo -> {
                val cur = navState.value.current
                val nextReturn = if (action.route == TunerRoute.Reference && cur != TunerRoute.Tuner) {
                    cur
                } else {
                    TunerRoute.Tuner
                }
                navState.value = NavState(current = action.route, returnTo = nextReturn)
            }
            is TunerUiAction.OpenCustomTuning -> {
                navState.value = NavState(
                    current = TunerRoute.CustomTuning,
                    returnTo = TunerRoute.Tuner,
                    customInstrument = action.instrument,
                )
            }
            TunerUiAction.NavigateBack -> {
                val cur = navState.value
                if (cur.current == TunerRoute.Reference) {
                    // Stop any ringing reference tone when leaving the Reference screen.
                    controller.stopTone()
                    navState.value = NavState(current = cur.returnTo, returnTo = TunerRoute.Tuner)
                } else if (cur.current != TunerRoute.Tuner) {
                    if (cur.current == TunerRoute.CustomTuning) {
                        controller.stopTone()
                    }
                    navState.value = NavState(current = TunerRoute.Tuner, returnTo = TunerRoute.Tuner)
                }
            }
            TunerUiAction.RequestMicPermission -> sendEffect(TunerUiEffect.RequestMicPermission)
            TunerUiAction.OpenSystemSettings -> sendEffect(TunerUiEffect.OpenSystemSettings)
        }
    }

    /** Stops listening and cancels store coroutines when the host tears down. */
    override fun close() {
        controller.stopListening()
        super.close()
    }
}
