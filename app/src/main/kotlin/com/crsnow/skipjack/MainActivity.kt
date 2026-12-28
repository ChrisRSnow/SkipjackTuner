package com.crsnow.skipjack

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.crsnow.skipjack.ui.FileOpener
import com.crsnow.skipjack.ui.FileSaver
import com.crsnow.skipjack.ui.LocalFileOpener
import com.crsnow.skipjack.ui.LocalAudioInput
import com.crsnow.skipjack.ui.LocalFileSaver
import com.crsnow.skipjack.ui.LocalKeepAwake
import com.crsnow.skipjack.ui.LocalMotionInput
import com.crsnow.skipjack.ui.LocalNotePlayer
import com.crsnow.skipjack.ui.LocalTunerLog
import com.crsnow.skipjack.ui.NotePlayer
import com.crsnow.skipjack.ui.SkipjackTheme
import com.crsnow.skipjack.ui.SettingsStore
import com.crsnow.skipjack.ui.TunerScreen
import com.crsnow.skipjack.ui.TunerSettingsRepository
import com.crsnow.skipjack.ui.TunerViewModel

class MainActivity : ComponentActivity() {
    private val player = NotePlayer(AndroidAudioOutput())

    // What's saved is copied across from its temporary file; not saved, it's deleted.
    private fun saveFileTo(uri: Uri?) {
        val file = pendingFile ?: return
        pendingFile = null
        val ok = uri != null && runCatching {
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
        }.getOrDefault(false)
        file.delete()
        Toast.makeText(this, if (uri == null) "Not saved" else if (ok) "Saved" else "Couldn't save the file", Toast.LENGTH_SHORT).show()
    }
    private val createWav = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav"), ::saveFileTo)
    private val createText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain"), ::saveFileTo)
    private val saver = FileSaver { fileName, mimeType, file ->
        pendingFile?.delete()
        pendingFile = file
        (if (mimeType == "text/plain") createText else createWav).launch(fileName)
    }

    // A microphone response file: read as text (at most a megabyte), with the name it's shown under.
    private var onOpened: ((String, String) -> Unit)? = null
    private val openText = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val then = onOpened
        onOpened = null
        if (uri == null || then == null) return@registerForActivityResult
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val text = runCatching {
            contentResolver.openInputStream(uri)?.use { String(it.readNBytesCompat(MAX_OPEN_BYTES), Charsets.UTF_8) }
        }.getOrNull()
        if (text == null) Toast.makeText(this, "Couldn't read that file", Toast.LENGTH_SHORT).show()
        else then(name, text)
    }
    private val opener = FileOpener { onText ->
        onOpened = onText
        openText.launch(arrayOf("*/*"))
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

    private val motion by lazy { AndroidMotionInput.of(this) }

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
        // The settings live in a view model over a repository, so they outlive a turned screen and persist.
        val repository = TunerSettingsRepository(PrefsStore(getSharedPreferences("tuner", Context.MODE_PRIVATE)))
        val vm = ViewModelProvider(this, viewModelFactory { initializer { TunerViewModel(repository) } })[TunerViewModel::class.java]
        setContent {
            SkipjackTheme {
                CompositionLocalProvider(
                    LocalNotePlayer provides player,
                    LocalFileSaver provides saver,
                    LocalFileOpener provides opener,
                    LocalAudioInput provides mic,
                    LocalKeepAwake provides ::keepAwake,
                    LocalTunerLog provides tunerLog,
                    LocalMotionInput provides motion,
                ) {
                    val settings by vm.settings.collectAsState()
                    TunerScreen(
                        tuning = settings.tuning,
                        onTuning = vm::setTuning,
                        referenceA = settings.referenceA,
                        onReferenceA = vm::setReferenceA,
                        thresholdDb = settings.thresholdDb,
                        onThresholdDb = vm::setThresholdDb,
                        ignoreRoomTones = settings.ignoreRoomTones,
                        onIgnoreRoomTones = vm::setIgnoreRoomTones,
                        sweeten = settings.sweeten,
                        onSweeten = vm::setSweeten,
                        presets = settings.presets,
                        onSavePreset = vm::savePreset,
                        onApplyPreset = vm::applyPreset,
                        onDeletePreset = vm::deletePreset,
                        micResponse = settings.micResponse,
                        onLoadMicResponse = { name, text ->
                            val points = vm.loadMicResponse(name, text)
                            Toast.makeText(
                                this,
                                if (points == null) "No frequency and dB pairs found in $name" else "Using $name ($points points)",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                        onRemoveMicResponse = vm::removeMicResponse,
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
        /** The most of a picked file read: a calibration file is a few tens of kilobytes. */
        const val MAX_OPEN_BYTES = 1 shl 20

        /** A file waiting for the document picker: here, so it outlives the activity if the screen turns meanwhile. */
        var pendingFile: java.io.File? = null
    }
}

/** Settings in the app's private shared preferences; values saved by earlier versions as numbers or flags read back as text. */
private class PrefsStore(private val prefs: SharedPreferences) : SettingsStore {
    override fun get(key: String): String? = prefs.all[key]?.toString()
    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/** Up to [limit] bytes of the stream (InputStream.readNBytes needs Android 13). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
