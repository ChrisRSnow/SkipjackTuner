package com.crsnow.skipjack.ui

import androidx.compose.runtime.staticCompositionLocalOf

const val MIN_REFERENCE_A = 415.0
const val MAX_REFERENCE_A = 466.0

/** The tuner's sensitivity: how far a sound must stand over the room's noise to be a note, dB. */
const val TUNER_THRESHOLD_DB = 30
const val MIN_TUNER_THRESHOLD_DB = 15
const val MAX_TUNER_THRESHOLD_DB = 45

/** Whether the tuner leaves out the room's steady tones (hum, a fan, a light's buzz) unless a string is much louder there. */
const val TUNER_IGNORE_ROOM_TONES = true

/** Saves a file the user asked for, through the document picker: the motion sensor test's readings, or a debug build's recording. */
fun interface FileSaver {
    /** Saves [file] as [fileName], then deletes it, saved or not. */
    fun saveFile(fileName: String, mimeType: String, file: java.io.File)
}

val LocalFileSaver = staticCompositionLocalOf<FileSaver?> { null }

/** Opens a file the user picks, through the document picker: here a microphone response file. */
fun interface FileOpener {
    /** Lets the user pick a file; [onText] gets its name and text, once read. */
    fun openText(onText: (name: String, text: String) -> Unit)
}

val LocalFileOpener = staticCompositionLocalOf<FileOpener?> { null }
