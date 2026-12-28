package com.crsnow.skipjack.ui

import androidx.lifecycle.ViewModel
import com.crsnow.skipjack.theory.Instruments
import com.crsnow.skipjack.theory.MicResponse
import com.crsnow.skipjack.theory.Tuning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

/** Where the platform keeps settings, as text by key (the app's private preferences on Android). */
interface SettingsStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/**
 * The tuner's settings, kept between launches in a [SettingsStore]: what each is called there, its
 * default, and the range it's held to. The one place that knows how they're stored.
 */
class TunerSettingsRepository(private val store: SettingsStore) {
    /** The tuning last picked, by name; null for the first launch's. */
    var tuningName: String?
        get() = store.get(KEY_TUNING)?.takeIf { it.isNotEmpty() }
        set(value) = store.put(KEY_TUNING, value.orEmpty())

    var referenceA: Double
        get() = store.get(KEY_REFERENCE_A)?.toDoubleOrNull()?.takeIf { it.isFinite() }?.coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A) ?: 440.0
        // To a tenth of a hertz (0.4 cents); a whole number as it always was, which an earlier version can read.
        set(value) = store.put(KEY_REFERENCE_A, ((value.coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A) * 10).roundToInt() / 10.0).toString().removeSuffix(".0"))

    var thresholdDb: Int
        get() = store.get(KEY_THRESHOLD)?.toIntOrNull()?.coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB) ?: TUNER_THRESHOLD_DB
        set(value) = store.put(KEY_THRESHOLD, value.coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB).toString())

    var ignoreRoomTones: Boolean
        get() = store.get(KEY_IGNORE_ROOM_TONES)?.toBooleanStrictOrNull() ?: TUNER_IGNORE_ROOM_TONES
        set(value) = store.put(KEY_IGNORE_ROOM_TONES, value.toString())

    /** The microphone's response file, as its points, and the file's name; null for none. */
    var micResponse: Pair<String, MicResponse>?
        get() {
            val name = store.get(KEY_MIC_NAME)?.takeIf { it.isNotEmpty() } ?: return null
            return MicResponse.parse(store.get(KEY_MIC_POINTS).orEmpty())?.let { name to it }
        }
        set(value) {
            store.put(KEY_MIC_POINTS, value?.second?.toText().orEmpty())
            store.put(KEY_MIC_NAME, value?.first.orEmpty())
        }

    /** Sweeter tuning offsets for an instrument type ([kind]): each string's offset in cents, the top string first. */
    fun sweetening(kind: String): List<Double> =
        store.get(KEY_SWEETEN + kind)?.split(",")?.mapNotNull { it.trim().toDoubleOrNull() }
            ?.map { it.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS) } ?: emptyList()

    fun setSweetening(kind: String, cents: List<Double>) =
        store.put(KEY_SWEETEN + kind, cents.joinToString(",") { it.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS).toString() })

    /**
     * The user's saved sweeter tuning offsets for an instrument type ([kind]), in the order saved. Kept one to a
     * line, the name then a tab then the offsets; a line that doesn't read back is skipped.
     */
    fun sweetenPresets(kind: String): List<SweetenPreset> =
        store.get(KEY_PRESETS + kind).orEmpty().lines().mapNotNull { line ->
            val name = line.substringBefore('\t', "").trim()
            if (name.isEmpty()) return@mapNotNull null
            val cents = line.substringAfter('\t').split(",").filter { it.isNotBlank() }
                .map { it.trim().toDoubleOrNull()?.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS) ?: return@mapNotNull null }
            SweetenPreset(name, cents)
        }

    fun setSweetenPresets(kind: String, presets: List<SweetenPreset>) =
        store.put(KEY_PRESETS + kind, presets.joinToString("\n") { p ->
            SweetenPreset.clean(p.name) + "\t" + p.cents.joinToString(",") { it.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS).toString() }
        })

    private companion object {
        const val KEY_TUNING = "tuning"
        const val KEY_REFERENCE_A = "referenceA"
        const val KEY_THRESHOLD = "thresholdDb"
        const val KEY_IGNORE_ROOM_TONES = "ignoreRoomTones"
        const val KEY_SWEETEN = "sweeten."
        const val KEY_PRESETS = "sweetenPresets."
        const val KEY_MIC_NAME = "micResponseName"
        const val KEY_MIC_POINTS = "micResponse"
    }
}

/** Sweeter tuning offsets the user saved under a [name]: each string's offset in cents, the top string first. */
data class SweetenPreset(val name: String, val cents: List<Double>) {
    /** Whether it's the same as the offsets in use: trailing zeros (strings left alone) don't count. */
    fun matches(sweeten: List<Double>) = cents.dropLastWhile { it == 0.0 } == sweeten.dropLastWhile { it == 0.0 }

    companion object {
        /** The longest name kept. */
        const val MAX_NAME = 40

        /** A name as kept: one line, no tabs, trimmed, at most [MAX_NAME] characters. */
        fun clean(name: String) = name.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(MAX_NAME).trim()
    }
}

/** What the tuner screen is set to: the tuning, concert pitch, microphone settings and the tuning's offsets. */
data class TunerSettings(
    val tuning: Tuning,
    val referenceA: Double,
    val thresholdDb: Int,
    val ignoreRoomTones: Boolean,
    /** For [tuning]'s instrument type, the top string first. */
    val sweeten: List<Double>,
    /** The saved sweeter tuning offsets for [tuning]'s instrument type. */
    val presets: List<SweetenPreset> = emptyList(),
    /** The microphone's response file's name, and its points; null for none. */
    val micResponse: Pair<String, MicResponse>? = null,
)

/**
 * The tuner's settings for the screen: read from the [TunerSettingsRepository] once, then changed
 * here and saved as they change. It outlives the activity when the screen turns.
 */
class TunerViewModel(private val repository: TunerSettingsRepository) : ViewModel() {
    private val _settings = MutableStateFlow(
        Instruments.byName(repository.tuningName).let { tuning ->
            TunerSettings(
                tuning, repository.referenceA, repository.thresholdDb, repository.ignoreRoomTones,
                repository.sweetening(kindOf(tuning)), repository.sweetenPresets(kindOf(tuning)), repository.micResponse,
            )
        },
    )
    val settings: StateFlow<TunerSettings> = _settings.asStateFlow()

    fun setTuning(tuning: Tuning) {
        repository.tuningName = tuning.name
        val kind = kindOf(tuning)
        _settings.update { it.copy(tuning = tuning, sweeten = repository.sweetening(kind), presets = repository.sweetenPresets(kind)) }
    }

    fun setReferenceA(hz: Double) {
        repository.referenceA = hz
        _settings.update { it.copy(referenceA = repository.referenceA) }
    }

    fun setThresholdDb(db: Int) {
        repository.thresholdDb = db
        _settings.update { it.copy(thresholdDb = repository.thresholdDb) }
    }

    fun setIgnoreRoomTones(on: Boolean) {
        repository.ignoreRoomTones = on
        _settings.update { it.copy(ignoreRoomTones = on) }
    }

    /** The current tuning's instrument type's offsets, the top string first (empty for none). */
    fun setSweeten(cents: List<Double>) {
        repository.setSweetening(kindOf(_settings.value.tuning), cents)
        _settings.update { it.copy(sweeten = cents) }
    }

    /**
     * Reads a microphone response file ([text], called [name]) and uses it, replacing any before.
     * Returns how many points it had, or null, with nothing changed, if it couldn't be read.
     */
    fun loadMicResponse(name: String, text: String): Int? {
        val response = MicResponse.parse(text) ?: return null
        val entry = (name.trim().ifEmpty { "Microphone response" }) to response
        repository.micResponse = entry
        _settings.update { it.copy(micResponse = entry) }
        return response.points
    }

    fun removeMicResponse() {
        repository.micResponse = null
        _settings.update { it.copy(micResponse = null) }
    }

    /**
     * Saves the offsets in use as a preset for the instrument type, under [name]; one of the same name
     * is replaced. A blank name saves nothing.
     */
    fun savePreset(name: String) {
        val clean = SweetenPreset.clean(name)
        if (clean.isEmpty()) return
        val preset = SweetenPreset(clean, _settings.value.sweeten.dropLastWhile { it == 0.0 })
        setPresets(_settings.value.presets.filterNot { it.name == clean } + preset)
    }

    /** Puts a saved preset's offsets in use. */
    fun applyPreset(preset: SweetenPreset) = setSweeten(preset.cents)

    fun deletePreset(name: String) = setPresets(_settings.value.presets.filterNot { it.name == name })

    private fun setPresets(presets: List<SweetenPreset>) {
        val kind = kindOf(_settings.value.tuning)
        repository.setSweetenPresets(kind, presets)
        _settings.update { it.copy(presets = repository.sweetenPresets(kind)) }
    }

    /** Offsets are kept per instrument type (Guitar, Bass …), or per tuning outside every group. */
    private fun kindOf(tuning: Tuning) = Instruments.groupOf(tuning)?.name ?: tuning.name
}
