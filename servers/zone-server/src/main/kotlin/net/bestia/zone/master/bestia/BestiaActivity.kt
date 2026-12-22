package net.bestia.zone.master.bestia

import net.bestia.protocol.BestiaActivityProto

/**
 * What a bestia is doing, for its status line. [kind] is CRAFTING, MINING, GATHERING, HAULING, BUILDING, CARRYING, FOLLOWING, FETCHING_FOOD,
 * EATING, HEALING, FIGHTING, RETREATING, SHELTERING, RESTING_AT_HOME, SLEEPING, GUARDING, NOTHING_TO_GATHER, CONTROLLED
 * (its player drives it, so its orders wait) or IDLE. At a station, [item] is what it makes, [done] of [total], at
 * [station] (its kind). [pause] says why the station waits or the bestia stopped, if it did.
 */
data class BestiaActivity(
  val kind: String,
  val item: String? = null,
  val done: Int? = null,
  val total: Int? = null,
  val station: String? = null,
  val pause: String? = null,
) {

  /** Proto3 has no null: an empty string or 0 says "none". */
  fun toBnet(): BestiaActivityProto.BestiaActivity {
    return BestiaActivityProto.BestiaActivity.newBuilder()
      .setKind(kind)
      .setItem(item.orEmpty())
      .setDone(done ?: 0)
      .setTotal(total ?: 0)
      .setStation(station.orEmpty())
      .setPause(pause.orEmpty())
      .build()
  }
}
