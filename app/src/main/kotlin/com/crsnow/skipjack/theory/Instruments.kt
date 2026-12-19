package com.crsnow.skipjack.theory

/** One instrument the tuner tunes, with its tunings, the usual one first. */
data class InstrumentGroup(val name: String, val tunings: List<Tuning>)

/** What the tuner tunes: the instrument picked, then (for one with several) its tuning. */
object Instruments {
    val groups: List<InstrumentGroup> = listOf(
        InstrumentGroup("Guitar", Tunings.all.filter { it.strings >= 6 && !it.name.startsWith("Bass") }),
        InstrumentGroup(
            "Bass",
            listOf(Tunings.all.first { it.name.startsWith("Bass") }, Tuning.parse("5-string (BEADG)", "B0 E1 A1 D2 G2")),
        ),
        InstrumentGroup("Ukulele", listOf(Tunings.all.first { it.name.startsWith("Ukulele") })),
        InstrumentGroup("Mandolin", listOf(Tuning.parse("Mandolin (GDAE)", "G3 D4 A4 E5"))),
        InstrumentGroup("Violin", listOf(TunerInstruments.all[0])),
        InstrumentGroup("Viola", listOf(Tuning.parse("Viola (CGDA)", "C3 G3 D4 A4"))),
        InstrumentGroup("Cello", listOf(TunerInstruments.all[1])),
        InstrumentGroup("Double bass", listOf(TunerInstruments.all[2])),
    )

    val all: List<Tuning> get() = groups.flatMap { it.tunings }

    fun groupOf(tuning: Tuning): InstrumentGroup? = groups.firstOrNull { tuning in it.tunings }

    /** A tuning by its name (as saved between launches), or the standard guitar's. */
    fun byName(name: String?): Tuning = all.firstOrNull { it.name == name } ?: all.first()
}
