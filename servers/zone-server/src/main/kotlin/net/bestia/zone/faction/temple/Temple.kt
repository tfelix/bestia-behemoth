package net.bestia.zone.faction.temple

import net.bestia.worldgen.core.Faction
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.stronghold.TrackProgress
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
  /** A standing temple's health when it was last written; 0 for whole. */
  val hp: Int = 0,
  val defense: TrackProgress = TrackProgress(),
  /** The Order's one citadel: a bigger temple, see factions.md#the-citadel. */
  val citadel: Boolean = false,
  /** The guards members hired; each stays until it is killed. */
  val guards: Int = 0,
)
