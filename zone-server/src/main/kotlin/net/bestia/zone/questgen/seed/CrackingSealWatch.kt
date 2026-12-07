package net.bestia.zone.questgen.seed

import net.bestia.zone.geometry.Vec3L

/** The world boss seals cracking now. A port: the event that cracks them sits above the quests. */
fun interface CrackingSealWatch {

  /** @return the boss each cracking crystal holds, and where it stands */
  fun crackingNow(): Map<Int, Vec3L>
}
