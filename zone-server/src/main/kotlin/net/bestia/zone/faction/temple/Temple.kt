package net.bestia.zone.faction.temple

import net.bestia.worldgen.core.Faction
import net.bestia.zone.geometry.Vec3L
import java.time.Instant

/** An Order's temple, while its site is built. [at] is the Cornerstone, in voxels. */
data class Temple(
  val siteStructureId: Long,
  val faction: Faction,
  val provinceIndex: Int,
  val at: Vec3L,
  val placedByMasterId: Long,
  val placedAt: Instant,
  val siteWorkedAt: Instant,
  val phasesDelivered: Int = 0,
  /** The quest of the phase that is open now; null between phases and once all are delivered. */
  val questId: Long? = null,
  /** Finished: the temple stands as an entity of its own, and its site is gone. */
  val standing: Boolean = false,
)
