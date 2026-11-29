package net.bestia.zone.honor

import net.bestia.worldgen.core.Faction

/** The Order the Circle opposes this Covenant week, if any. A port: the Covenant sits above the honor slice. */
fun interface CircleReading {

  fun opposedByCircle(): Faction?
}
