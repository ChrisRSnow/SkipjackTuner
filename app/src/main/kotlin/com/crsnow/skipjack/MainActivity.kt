package com.crsnow.skipjack

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.crsnow.skipjack.theory.Instruments
import com.crsnow.skipjack.theory.Tuning
import com.crsnow.skipjack.ui.FileSaver
import com.crsnow.skipjack.ui.LocalAudioInput
import com.crsnow.skipjack.ui.LocalFileSaver
import com.crsnow.skipjack.ui.LocalKeepAwake
import com.crsnow.skipjack.ui.LocalNotePlayer
import com.crsnow.skipjack.ui.LocalTunerLog
import com.crsnow.skipjack.ui.MAX_REFERENCE_A
import com.crsnow.skipjack.ui.MAX_TUNER_THRESHOLD_DB
import com.crsnow.skipjack.ui.MIN_REFERENCE_A
import com.crsnow.skipjack.ui.MIN_TUNER_THRESHOLD_DB
import com.crsnow.skipjack.ui.NotePlayer
import com.crsnow.skipjack.ui.SkipjackTheme
import com.crsnow.skipjack.ui.TUNER_IGNORE_ROOM_TONES
import com.crsnow.skipjack.ui.TUNER_THRESHOLD_DB
import com.crsnow.skipjack.ui.TunerScreen

class MainActivity : ComponentActivity() {
    private val player = NotePlayer(AndroidAudioOutput())

    // A debug build's recording is copied across from its temporary file; not saved, it's deleted.
    private fun saveFileTo(uri: Uri?) {
        val file = pendingFile ?: return
        pendingFile = null
        val ok = uri != null && runCatching {
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        }.getOrDefault(false)
        file.delete()
        Toast.makeText(this, if (uri == null) "Recording not saved" else if (ok) "Saved" else "Couldn't save the file", Toast.LENGTH_SHORT).show()
    }
    private val createWav = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav"), ::saveFileTo)
    private val saver = FileSaver { fileName, _, file ->
        pendingFile?.delete()
        pendingFile = file
        createWav.launch(fileName)
    }

    // The microphone is asked for the first time the tuner listens.
    private var onMicAnswer: ((Boolean) -> Unit)? = null
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onMicAnswer?.invoke(granted)
        onMicAnswer = null
    }
    private val mic = AndroidAudioInput(this) { answer ->
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) answer(true)
        else {
            onMicAnswer = answer
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /** Debug builds only: what the tuner hears and reads, for testing it (tools/phone_run.py). */
    private val tunerLog by lazy { if (isDebuggable()) AndroidTunerLog(this) else null }

    private fun isDebuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /**
     * While the tuner is on screen: no screen timeout, and if the screen does go off (power button)
     * waking it shows the tuner straight over the lock screen, with both hands on the instrument.
     */
    @Suppress("DEPRECATION")
    private fun keepAwake(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(on)
        else if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The instrument, concert pitch and microphone settings are kept between launches.
        val prefs = getSharedPreferences("tuner", Context.MODE_PRIVATE)
        var tuning by mutableStateOf(Instruments.byName(prefs.getString("tuning", null)))
        var referenceA by mutableIntStateOf(prefs.getInt("referenceA", 440).coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A))
        var thresholdDb by mutableIntStateOf(
            prefs.getInt("thresholdDb", TUNER_THRESHOLD_DB).coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB),
        )
        var ignoreRoomTones by mutableStateOf(prefs.getBoolean("ignoreRoomTones", TUNER_IGNORE_ROOM_TONES))
        var strobeView by mutableStateOf(prefs.getBoolean("strobe", false))
        // Sweetened tunings, one per instrument type: each string's offset in cents, the top string first.
        fun sweetKey(t: Tuning) = "sweeten." + (Instruments.groupOf(t)?.name ?: t.name)
        fun loadSweet(t: Tuning) = prefs.getString(sweetKey(t), null)?.split(",")?.mapNotNull { it.toDoubleOrNull() } ?: emptyList()
        var sweeten by mutableStateOf(loadSweet(tuning))
        setContent {
            SkipjackTheme {
                CompositionLocalProvider(
                    LocalNotePlayer provides player,
                    LocalFileSaver provides saver,
                    LocalAudioInput provides mic,
                    LocalKeepAwake provides ::keepAwake,
                    LocalTunerLog provides tunerLog,
                ) {
                    TunerScreen(
                        tuning = tuning,
                        onTuning = { tuning = it; sweeten = loadSweet(it); prefs.edit().putString("tuning", it.name).apply() },
                        referenceA = referenceA,
                        onReferenceA = { hz ->
                            referenceA = hz.coerceIn(MIN_REFERENCE_A, MAX_REFERENCE_A)
                            prefs.edit().putInt("referenceA", referenceA).apply()
                        },
                        thresholdDb = thresholdDb,
                        onThresholdDb = { db ->
                            thresholdDb = db.coerceIn(MIN_TUNER_THRESHOLD_DB, MAX_TUNER_THRESHOLD_DB)
                            prefs.edit().putInt("thresholdDb", thresholdDb).apply()
                        },
                        ignoreRoomTones = ignoreRoomTones,
                        onIgnoreRoomTones = { on -> ignoreRoomTones = on; prefs.edit().putBoolean("ignoreRoomTones", on).apply() },
                        strobeView = strobeView,
                        onStrobeView = { on -> strobeView = on; prefs.edit().putBoolean("strobe", on).apply() },
                        sweeten = sweeten,
                        onSweeten = { cents ->
                            sweeten = cents
                            prefs.edit().apply {
                                if (cents.isEmpty()) remove(sweetKey(tuning)) else putString(sweetKey(tuning), cents.joinToString(","))
                            }.apply()
                        },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        player.release()
        mic.stop()
        super.onDestroy()
    }

    private companion object {
        /** A recording waiting for the document picker: here, so it outlives the activity if the screen turns meanwhile. */
        var pendingFile: java.io.File? = null
    }
}
