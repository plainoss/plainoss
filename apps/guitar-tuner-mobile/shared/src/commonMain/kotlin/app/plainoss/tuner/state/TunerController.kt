package app.plainoss.tuner.state

import app.plainoss.tuner.audio.AudioInput
import app.plainoss.tuner.audio.TonePlayer
import app.plainoss.tuner.dsp.PitchTracker
import app.plainoss.tuner.music.Instrument
import app.plainoss.tuner.music.Pitches
import app.plainoss.tuner.music.Tuning
import app.plainoss.tuner.music.Tunings
import app.plainoss.tuner.tone.ToneSynth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    init {
        scope.launch {
            val custom = store.customTunings.first()
            _custom.value = custom
            applySettings(store.settings.first(), persist = false)
            _loaded.value = true
        }
    }

    val tuning: Tuning get() = engine.tuning

    /** Starts the microphone. Call when the tuner screen is visible and permission is granted. */
    fun startListening() {
        if (listenJob?.isActive == true) return
        _problem.value = InputProblem.None
        listenJob = scope.launch {
            var instrument: Instrument? = null
            var tracker: PitchTracker? = null
            try {
                // Pitch analysis runs on the DSP dispatcher; only finished states reach the collector.
                audio.samples(CHUNK)
                    .mapNotNull { chunk ->
                        val tuningNow = engine.tuning
                        if (tracker == null || instrument != tuningNow.instrument) {
                            instrument = tuningNow.instrument
                            tracker = PitchTracker(audio.sampleRate, if (tuningNow.instrument.needsLongWindow) 8192 else 4096)
                        }
                        val reading = tracker!!.process(chunk) ?: return@mapNotNull null
                        // Publish under the lock so a reading can never overwrite a newer tuning change.
                        engineLock.withLock { engine.onReading(reading, nowMs()).also { _state.value = it } }
                    }
                    .flowOn(dspDispatcher)
                    .collect {}
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _problem.value = InputProblem.MicUnavailable
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        tones.stop()
    }

    fun updateSettings(transform: (TunerSettings) -> TunerSettings) {
        val new = transform(_settings.value)
        if (new != _settings.value) scope.launch { applySettings(new, persist = true) }
    }

    fun selectTuning(id: String) = updateSettings { it.copy(tuningId = id) }

    fun setMode(mode: DetectMode) = updateSettings { it.copy(mode = mode) }

    /** Pick mode: compare against this string. */
    fun selectString(index: Int) {
        scope.launch {
            engineLock.withLock {
                if (_settings.value.mode != DetectMode.Pick) {
                    val s = _settings.value.copy(mode = DetectMode.Pick)
                    _settings.value = s
                    engine.updateSettings(s)
                    store.saveSettings(s)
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
        scope.launch(dspDispatcher) {
            val samples = when (s.tone) {
                ToneKind.Pluck -> ToneSynth.pluck(hz, tones.sampleRate, 3.0)
                ToneKind.Sine -> ToneSynth.sine(hz, tones.sampleRate, 2.5)
            }
            // A missing or busy audio output must never take the tuner down.
            runCatching { tones.play(samples) }
        }
    }

    /** Short confirmation blip when a string locks, if enabled. */
    fun playLockSound() {
        if (!_settings.value.lockSound) return
        scope.launch(dspDispatcher) { runCatching { tones.play(ToneSynth.sine(1760.0, tones.sampleRate, 0.09)) } }
    }

    /** Saves a new custom tuning (or replaces one with the same id) and selects it. */
    fun saveCustomTuning(tuning: Tuning) {
        val list = _custom.value.filterNot { it.id == tuning.id } + tuning.copy(custom = true)
        _custom.value = list
        scope.launch {
            store.saveCustomTunings(list)
            applySettings(_settings.value.copy(tuningId = tuning.id), persist = true)
        }
    }

    fun deleteCustomTuning(id: String) {
        val list = _custom.value.filterNot { it.id == id }
        _custom.value = list
        scope.launch {
            store.saveCustomTunings(list)
            if (_settings.value.tuningId == id) applySettings(_settings.value.copy(tuningId = Tunings.default.id), persist = true)
        }
    }

    private suspend fun applySettings(new: TunerSettings, persist: Boolean) {
        val tuning = Tunings.find(new.tuningId, _custom.value) ?: Tunings.default
        val fixed = if (tuning.id != new.tuningId) new.copy(tuningId = tuning.id) else new
        engineLock.withLock {
            engine.setTuning(tuning)
            engine.updateSettings(fixed)
            _settings.value = fixed
            _state.value = engine.state
        }
        if (persist) store.saveSettings(fixed)
    }

    companion object {
        /** Samples per input chunk: about 21 ms at 48 kHz. */
        const val CHUNK = 1024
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
