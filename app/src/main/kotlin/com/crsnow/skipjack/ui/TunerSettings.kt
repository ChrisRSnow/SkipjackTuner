package com.crsnow.skipjack.ui

import androidx.lifecycle.ViewModel
import com.crsnow.skipjack.theory.Instruments
import com.crsnow.skipjack.theory.Tuning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    var referenceA: Int
        get() = store.get(KEY_REFERENCE_A)?.toIntOrNull()?.coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A) ?: 440
        set(value) = store.put(KEY_REFERENCE_A, value.coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A).toString())

    var thresholdDb: Int
        get() = store.get(KEY_THRESHOLD)?.toIntOrNull()?.coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB) ?: TUNER_THRESHOLD_DB
        set(value) = store.put(KEY_THRESHOLD, value.coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB).toString())

    var ignoreRoomTones: Boolean
        get() = store.get(KEY_IGNORE_ROOM_TONES)?.toBooleanStrictOrNull() ?: TUNER_IGNORE_ROOM_TONES
        set(value) = store.put(KEY_IGNORE_ROOM_TONES, value.toString())

    /** A sweetened tuning for an instrument type ([kind]): each string's offset in cents, the top string first. */
    fun sweetening(kind: String): List<Double> =
        store.get(KEY_SWEETEN + kind)?.split(",")?.mapNotNull { it.trim().toDoubleOrNull() }
            ?.map { it.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS) } ?: emptyList()

    fun setSweetening(kind: String, cents: List<Double>) =
        store.put(KEY_SWEETEN + kind, cents.joinToString(",") { it.coerceIn(-MAX_SWEETEN_CENTS, MAX_SWEETEN_CENTS).toString() })

    private companion object {
        const val KEY_TUNING = "tuning"
        const val KEY_REFERENCE_A = "referenceA"
        const val KEY_THRESHOLD = "thresholdDb"
        const val KEY_IGNORE_ROOM_TONES = "ignoreRoomTones"
        const val KEY_SWEETEN = "sweeten."
    }
}

/** What the tuner screen is set to: the tuning, concert pitch, microphone settings and the tuning's sweetening. */
data class TunerSettings(
    val tuning: Tuning,
    val referenceA: Int,
    val thresholdDb: Int,
    val ignoreRoomTones: Boolean,
    /** For [tuning]'s instrument type, the top string first. */
    val sweeten: List<Double>,
)

/**
 * The tuner's settings for the screen: read from the [TunerSettingsRepository] once, then changed
 * here and saved as they change. It outlives the activity when the screen turns.
 */
class TunerViewModel(private val repository: TunerSettingsRepository) : ViewModel() {
    private val _settings = MutableStateFlow(
        Instruments.byName(repository.tuningName).let { tuning ->
            TunerSettings(tuning, repository.referenceA, repository.thresholdDb, repository.ignoreRoomTones, repository.sweetening(kindOf(tuning)))
        },
    )
    val settings: StateFlow<TunerSettings> = _settings.asStateFlow()

    fun setTuning(tuning: Tuning) {
        repository.tuningName = tuning.name
        _settings.update { it.copy(tuning = tuning, sweeten = repository.sweetening(kindOf(tuning))) }
    }

    fun setReferenceA(hz: Int) {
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

    /** The current tuning's instrument type's sweetening, the top string first (empty for none). */
    fun setSweeten(cents: List<Double>) {
        repository.setSweetening(kindOf(_settings.value.tuning), cents)
        _settings.update { it.copy(sweeten = cents) }
    }

    /** Sweetening is kept per instrument type (Guitar, Bass …), or per tuning outside every group. */
    private fun kindOf(tuning: Tuning) = Instruments.groupOf(tuning)?.name ?: tuning.name
}
