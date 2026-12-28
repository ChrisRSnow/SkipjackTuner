package com.crsnow.skipjack.ui

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.crsnow.skipjack.BuildConfig
import com.crsnow.skipjack.theory.MotionPitch
import com.crsnow.skipjack.theory.TunerReading
import com.crsnow.skipjack.theory.Tuning
import com.crsnow.skipjack.theory.openNote
import com.crsnow.skipjack.theory.tunerReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The motion sensor test: what the phone's accelerometer makes of a string with the phone held against the
 * instrument, beside what the microphone hears of it ([heard], settled when [sure]), string by string, with the
 * readings behind it to save. The targets are [tuning]'s strings with A4 at [referenceA], each moved by its
 * [offsets] in cents.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MotionTest(
    input: MotionInput, tuning: Tuning, referenceA: Double, offsets: List<Double>, heard: TunerReading?, sure: Boolean,
    saver: FileSaver?, onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    // Held against an instrument the phone's at any angle: the screen stays as it is, and what's been felt with it.
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        onDispose { if (before != null) activity.requestedOrientation = before }
    }

    val strings = remember(tuning, referenceA, offsets) {
        tuning.midi.mapIndexed { s, midi -> referenceA * 2.0.pow((midi + offsets.getOrElse(s) { 0.0 } / 100 - 69) / 12) }
    }
    val engine = remember(input, strings) { MotionEngine(input, strings) }
    val view by engine.view.collectAsState()
    LifecycleStartEffect(engine) {
        engine.start()
        onStopOrDispose { engine.stop() }
    }
    LaunchedEffect(engine, heard?.hz, sure) { engine.heard(heard?.hz, sure) }

    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    fun save(saver: FileSaver) {
        saving = true
        val now = LocalDateTime.now()
        val notes = listOf(
            "Skipjack Tuner ${BuildConfig.VERSION_NAME} motion sensor test, ${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}",
            "listening for ${tuning.name}: ${tuning.midi.indices.joinToString(" ") { tuning.openNote(it) }}, A4 at ${referenceText(referenceA)}",
        )
        scope.launch {
            val file = withContext(Dispatchers.IO) { Tape.newFile(".txt").also { engine.write(it, notes) } }
            saver.saveFile("skipjack-motion-${now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.txt", "text/plain", file)
            saving = false
        }
    }

    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val slow = view.rate > 0 && view.rate < MotionEngine.TOO_SLOW
    // What it can tell goes by its rate; until that's known, or if it's held back, by the usual one.
    val limit = MotionPitch.HIGHEST * if (view.rate > 0 && !slow) view.rate else MotionPitch.SLOWEST
    val within = strings.map { it < limit }
    val felt = view.felt
    // A string the microphone's sure of and the sensor hardly feels, for a second on end: the phone isn't close enough.
    val hardly = heard != null && sure && heard.onString && within[heard.string] && view.strengthDb < WEAK_DB && !slow
    var weak by remember { mutableStateOf(false) }
    LaunchedEffect(hardly) {
        if (hardly) delay(1000)
        weak = hardly
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Motion sensor test") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Text("←", Modifier.semantics { contentDescription = "Back to the tuner" }, fontSize = 24.sp) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Press the back of the phone flat against the instrument, near the bridge, and hold it still. A thin cloth " +
                    "between them protects the varnish. Then pluck one open string at a time and let it ring for three seconds.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (slow) Text(
                "The phone is holding its sensor to ${view.rate.roundToInt()} readings a second, too few to feel a string. " +
                    "It does that while microphone access is switched off for the whole phone.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
            if (within.none { it }) Text(
                "All of this instrument's strings are too high for the phone's sensor, which can tell only those under " +
                    "${limit.roundToInt()} Hz. Pick a bass, double bass, cello or guitar.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // What the sensor feels of a string it can't tell looks like a lower one's, so that isn't shown.
                val tooHigh = heard != null && sure && heard.onString && !within[heard.string]
                Read(
                    "Felt by the sensor",
                    felt?.takeIf { !tooHigh }?.let { tunerReading(it.hz, tuning, it.string, null, referenceA, offsets) },
                    tuning, felt?.sure == true, if (tooHigh) "${tuning.openNote(heard.string)} is too high for it" else " ", Modifier.weight(1f),
                )
                Read("Heard by the mic", heard, tuning, sure, " ", Modifier.weight(1f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Vibration: ${view.strengthDb.roundToInt()} dB over the sensor's own noise", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { (view.strengthDb / STRONG_DB).coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth())
                Text(
                    if (weak) "It hardly feels that string: press the phone closer, or nearer the bridge." else " ",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Line("String", "Felt right", "From the mic's", MaterialTheme.typography.labelMedium, bold = true)
                HorizontalDivider()
                for (s in strings.indices) {
                    val r = view.results[s]
                    Line(
                        tuning.openNote(s),
                        when {
                            !within[s] -> "too high"
                            r.looks == 0 -> "–"
                            else -> "${(100.0 * r.felt / r.looks).roundToInt()} % of ${r.looks}" + if (r.wrong > 0) ", ${r.wrong} wrong" else ""
                        },
                        r.cents?.let { signed(it) } ?: "–",
                        MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "How often the sensor knew the string the mic was hearing, and how far its pitch was from the mic's.",
                    style = MaterialTheme.typography.bodySmall, color = quiet,
                )
            }
            if (saver != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { save(saver) }, enabled = view.seconds > 0 && !saving) { Text(if (saving) "Saving…" else "Save the readings…") }
                Text(
                    "${clock(view.seconds)} kept. The file holds the sensor's readings and both sets of pitches, but no sound.",
                    style = MaterialTheme.typography.bodySmall, color = quiet,
                )
            }
        }
    }
}

/** A pitch as one of the two reads it, under a [title]: the note, how far it's off and its frequency, or [otherwise]. */
@Composable
private fun Read(title: String, reading: TunerReading?, tuning: Tuning, sure: Boolean, otherwise: String, modifier: Modifier) {
    Column(modifier.alpha(if (reading == null || sure) 1f else 0.45f)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            reading?.let { if (it.onString) tuning.openNote(it.string) else it.note } ?: "–",
            fontSize = 40.sp, fontWeight = FontWeight.Bold,
            color = reading?.let { centsColor(it.cents) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            reading?.let { "${signed(it.cents)}  ·  ${"%.2f".format(it.hz)} Hz" } ?: otherwise,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** A line of the results, in three columns. */
@Composable
private fun Line(string: String, felt: String, cents: String, style: TextStyle, bold: Boolean = false) {
    val weight = if (bold) FontWeight.Bold else null
    Row(Modifier.fillMaxWidth()) {
        Text(string, Modifier.weight(0.7f), style = style, fontWeight = weight)
        Text(felt, Modifier.weight(1.6f), style = style, fontWeight = weight)
        Text(cents, Modifier.weight(1.2f), style = style, fontWeight = weight, textAlign = TextAlign.End)
    }
}

/** Cents to a tenth, with their sign: +1.2 ¢, −0.4 ¢. */
private fun signed(cents: Double): String = (if (cents < 0) "−" else "+") + "%.1f ¢".format(abs(cents))

/** A vibration this strong fills the bar; one under the other is hardly felt. */
private const val STRONG_DB = 60.0
private const val WEAK_DB = 15.0
