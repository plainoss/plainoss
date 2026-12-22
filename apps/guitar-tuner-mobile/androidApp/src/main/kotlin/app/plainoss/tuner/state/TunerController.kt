package app.plainoss.tuner.state

import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.dsp.PitchTracker
import app.plainoss.tuner.dsp.TrackerOptions
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlin.concurrent.Volatile
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/** Persists settings and custom tunings on the device. */
interface SettingsStore {
    val settings: Flow<TunerSettings>
    val customTunings: Flow<List<Tuning>>

    suspend fun saveSettings(settings: TunerSettings)

    suspend fun saveCustomTunings(tunings: List<Tuning>)
}

/** Why listening stopped, so the UI can say what to do. */
enum class InputProblem { None, MicUnavailable }

/**
 * The tuner's single source of truth, shared by Android and iOS: owns settings, the pitch
 * tracker and the engine, and exposes everything the UI draws as [StateFlow]s.
 */
class TunerController(
    private val audio: AudioInput,
    private val tones: TonePlayer,
    private val store: SettingsStore,
    private val scope: CoroutineScope,
    private val dspDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nowMs: () -> Long = TimeSource.Monotonic.markNow().let { start -> { start.elapsedNow().inWholeMilliseconds } },
) {
    private val engine = TunerEngine()
    private val engineLock = Mutex()

    private val _settings = MutableStateFlow(TunerSettings())
    val settings: StateFlow<TunerSettings> = _settings.asStateFlow()

    private val _custom = MutableStateFlow<List<Tuning>>(emptyList())
    val customTunings: StateFlow<List<Tuning>> = _custom.asStateFlow()

    private val _state = MutableStateFlow(engine.state)
    val state: StateFlow<TunerUiState> = _state.asStateFlow()

    private val _problem = MutableStateFlow(InputProblem.None)
    val problem: StateFlow<InputProblem> = _problem.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    /** True once stored settings are read, so the first screen does not flash the welcome page. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var listenJob: Job? = null
    private var toneJob: Job? = null

    /**
     * Until this time the microphone hears the app's own reference tone or lock blip; readings
     * are treated as silence so a tone can never tick a string that was not played.
     */
    @Volatile
    private var mutedUntilMs = 0L
    private var stoppedAtMs: Long? = null

    init {
        scope.launch {
            val custom = store.customTunings.first()
            _custom.value = custom
            applySettings(persist = false) { _ -> store.settings.first() }
            _loaded.value = true
        }
    }

    val tuning: Tuning get() = engine.tuning

    /** Starts the microphone. Call when the tuner screen is visible and permission is granted. */
    fun startListening() {
        if (listenJob?.isActive == true) return
        // Checks from a tune-up minutes ago say nothing about the strings now.
        if (stoppedAtMs != null && nowMs() - stoppedAtMs!! > STALE_PROGRESS_MS) tuneAgain()
        _problem.value = InputProblem.None
        listenJob = scope.launch {
            var instrument: Instrument? = null
            var tracker: PitchTracker? = null
            var targetsFor: Triple<Tuning, Int, DetectMode>? = null
            var targets: DoubleArray? = null
            var wasMuted = false
            var restarts = 0
            while (true) {
                try {
                    // Pitch analysis runs on the DSP dispatcher; only finished states reach the collector.
                    audio.samples(CHUNK)
                        .mapNotNull { chunk ->
                            restarts = 0
                            val tuningNow = engine.tuning
                            if (tracker == null || instrument != tuningNow.instrument) {
                                instrument = tuningNow.instrument
                                tracker = PitchTracker(
                                    audio.sampleRate,
                                    if (tuningNow.instrument.needsLongWindow) 8192 else 4096,
                                    options = TrackerOptions.StringLed,
                                )
                            }
                            val t = tracker!!
                            // The strings being tuned steer the tracker away from other sounds;
                            // chromatic mode has no strings.
                            val settingsNow = engine.settings
                            val key = Triple(tuningNow, settingsNow.a4, settingsNow.mode)
                            if (key != targetsFor) {
                                targetsFor = key
                                targets = if (settingsNow.mode == DetectMode.Chromatic) null
                                else tuningNow.notes.distinct().map { Pitches.hz(it, settingsNow.a4.toDouble()) }.toDoubleArray()
                            }
                            t.targetsHz = targets
                            var reading = t.process(chunk) ?: return@mapNotNull null
                            val now = nowMs()
                            if (now < mutedUntilMs) {
                                wasMuted = true
                                reading = reading.copy(hz = null)
                            } else if (wasMuted) {
                                // Forget the tone the tracker may still be holding.
                                wasMuted = false
                                t.reset()
                                reading = reading.copy(hz = null)
                            }
                            // Publish under the lock so a reading can never overwrite a newer tuning change.
                            engineLock.withLock { engine.onReading(reading, now).also { _state.value = it } }
                        }
                        .flowOn(dspDispatcher)
                        .collect {}
                    return@launch
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Tolerate multi-event route switches (e.g., Bluetooth HFP/A2DP transitions).
                    if (restarts++ >= MAX_AUDIO_RESTARTS) {
                        _problem.value = InputProblem.MicUnavailable
                        return@launch
                    }
                    tracker = null
                    delay(RESTART_DELAY_MS)
                }
            }
        }
    }

    fun stopListening() {
        if (listenJob?.isActive == true) stoppedAtMs = nowMs()
        listenJob?.cancel()
        listenJob = null
        stopTone()
    }

    /** Stops any currently ringing reference tone without interrupting mic listening. */
    fun stopTone() {
        toneJob?.cancel()
        toneJob = null
        tones.stop()
    }

    /** Applies [transform] to the newest settings atomically, so quick changes never overwrite each other. */
    fun updateSettings(transform: (TunerSettings) -> TunerSettings) {
        scope.launch { applySettings(persist = true) { transform(it) } }
    }

    fun selectTuning(id: String) = updateSettings { it.copy(tuningId = id) }

    fun setMode(mode: DetectMode) = updateSettings { it.copy(mode = mode) }

    /** Pick mode: compare against this string. */
    fun selectString(index: Int) {
        scope.launch {
            engineLock.withLock {
                val current = _settings.value
                val s = if (current.mode != DetectMode.Pick) current.copy(mode = DetectMode.Pick) else null
                // Not persisted: a peg tap picks a string for now; the next launch starts in the saved mode.
                if (s != null) {
                    _settings.value = s
                    engine.updateSettings(s)
                }
                engine.select(index)
                _state.value = engine.state
            }
        }
    }

    fun tuneAgain() {
        scope.launch { engineLock.withLock { engine.clearProgress(); _state.value = engine.state } }
    }

    /** Plays the target note of string [index] as a reference tone. */
    fun playReference(index: Int) {
        val t = engine.tuning
        if (index !in t.notes.indices) return
        playNote(t.notes[index])
    }

    fun playNote(midi: Int) {
        val s = _settings.value
        val hz = Pitches.hz(midi, s.a4.toDouble())
        toneJob?.cancel()
        toneJob = scope.launch(dspDispatcher) {
            val seconds = if (s.tone == ToneKind.Pluck) 3.0 else 2.5
            val samples = when (s.tone) {
                ToneKind.Pluck -> ToneSynth.pluck(hz, tones.sampleRate, seconds)
                ToneKind.Sine -> ToneSynth.sine(hz, tones.sampleRate, seconds)
            }
            ensureActive()
            playMuted(samples, seconds)
        }
    }

    /** Short confirmation blip when a string locks, if enabled. */
    fun playLockSound() {
        if (!_settings.value.lockSound) return
        toneJob?.cancel()
        toneJob = scope.launch(dspDispatcher) {
            val samples = ToneSynth.sine(1760.0, tones.sampleRate, 0.09)
            ensureActive()
            playMuted(samples, 0.09)
        }
    }

    private fun playMuted(samples: FloatArray, seconds: Double) {
        mutedUntilMs = nowMs() + (seconds * 1000).toLong() + TONE_ECHO_MS
        // A missing or busy audio output must never take the tuner down.
        try {
            tones.play(samples)
        } catch (_: Exception) {
        }
    }

    /** Saves a new custom tuning (or replaces one with the same id) and selects it. */
    fun saveCustomTuning(tuning: Tuning) {
        val list = _custom.value.filterNot { it.id == tuning.id } + tuning.copy(custom = true)
        _custom.value = list
        scope.launch {
            store.saveCustomTunings(list)
            applySettings(persist = true) { it.copy(tuningId = tuning.id) }
        }
    }

    fun deleteCustomTuning(id: String) {
        val list = _custom.value.filterNot { it.id == id }
        _custom.value = list
        scope.launch {
            store.saveCustomTunings(list)
            applySettings(persist = true) { if (it.tuningId == id) it.copy(tuningId = Tunings.default.id) else it }
        }
    }

    /** Restores a previously deleted custom tuning (e.g. via Undo) without forcing selection unless [select] is true. */
    fun restoreCustomTuning(tuning: Tuning, select: Boolean) {
        val restored = tuning.copy(custom = true)
        val list = _custom.value.filterNot { it.id == restored.id } + restored
        _custom.value = list
        scope.launch {
            store.saveCustomTunings(list)
            if (select) {
                applySettings(persist = true) { it.copy(tuningId = restored.id) }
            }
        }
    }

    /** Transforms the current settings under the engine lock; disk writes happen after releasing it. */
    private suspend fun applySettings(persist: Boolean, transform: suspend (TunerSettings) -> TunerSettings) {
        val saved = engineLock.withLock {
            val old = _settings.value
            val new = transform(old)
            val tuning = Tunings.find(new.tuningId, _custom.value) ?: Tunings.default
            var fixed = if (tuning.id != new.tuningId) new.copy(tuningId = tuning.id) else new
            if (fixed.tuningId != old.tuningId && _loaded.value) {
                val recent = (listOf(old.tuningId) + old.recentTunings).filter { it != fixed.tuningId }.distinct()
                fixed = fixed.copy(recentTunings = recent.take(TunerSettings.RECENT_COUNT))
            }
            engine.setTuning(tuning)
            engine.updateSettings(fixed)
            // State first: whoever sees the new settings must also see the matching tuner state.
            _state.value = engine.state
            _settings.value = fixed
            fixed.takeIf { it != old }
        }
        if (persist && saved != null) store.saveSettings(saved)
    }

    companion object {
        /** Samples per input chunk: about 21 ms at 48 kHz. */
        const val CHUNK = 1024

        /** Extra quiet time after a tone for room echo and the tracker's attack. */
        const val TONE_ECHO_MS = 350L
        const val RESTART_DELAY_MS = 500L
        const val MAX_AUDIO_RESTARTS = 3
        const val STALE_PROGRESS_MS = 120_000L
    }
}

/** Settings kept in memory only, for previews, tests and screenshots. */
class InMemorySettingsStore(
    initial: TunerSettings = TunerSettings(),
    custom: List<Tuning> = emptyList(),
) : SettingsStore {
    private val s = MutableStateFlow(initial)
    private val c = MutableStateFlow(custom)
    override val settings: Flow<TunerSettings> = s
    override val customTunings: Flow<List<Tuning>> = c
    override suspend fun saveSettings(settings: TunerSettings) = s.update { settings }
    override suspend fun saveCustomTunings(tunings: List<Tuning>) = c.update { tunings }
}
