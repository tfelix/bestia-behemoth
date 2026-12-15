package net.bestia.zone.worldevent.rift

import net.bestia.zone.worldevent.persistence.StoredRift
import org.springframework.boot.context.properties.ConfigurationProperties

/** How a rift grows, pulls and ends. `RiftCalibrationTest` checks the numbers feel as the design asks. */
@ConfigurationProperties("world-events.rift")
data class RiftConfig(

  /** Bestia days a knot gathers before it opens, rolled between the two. Time for players to find and prepare. */
  val knotMinBestiaDays: Double = 2.5,
  val knotMaxBestiaDays: Double = 4.5,

  /** Real hours an open rift stands before it collapses. */
  val openRealHours: Double = 24.0,

  /** How far a knot pulls, and how far an open rift pulls at its last stage, in metres. */
  val knotRadiusMetres: Double = 300.0,
  val openRadiusMetres: Double = 1500.0,

  /** Share of a cell's mana above [drainedDensity] a knot and an open rift pull in per real minute, at the centre. */
  val knotPullPerMinute: Double = 0.002,
  val openPullPerMinute: Double = 0.004,

  /** A rift drains the land to here and no further: the eerie calm around a knot. */
  val drainedDensity: Double = 0.05,

  /** A knot whose surroundings fall below this density loses its hold and dissolves. */
  val dissolveBelow: Double = 0.6,

  /** How far a collapse spills its mana, in metres. Heaviest at the centre. */
  val spillRadiusMetres: Double = 300.0,

  /** Real minutes between two waves out of an open gate, rolled between the two. */
  val waveMinRealMinutes: Double = 20.0,
  val waveMaxRealMinutes: Double = 30.0,

  /** Bestia in a wave while players stand near the gate, and while nobody does. */
  val waveSizeWatched: Int = 5,
  val waveSizeUnwatched: Int = 2,

  /** How near the gate a master counts as watching it, in metres. */
  val watchRadiusMetres: Double = 1500.0,

  /** Levels a wave bestia gains per stage, over its kin's highest. */
  val waveLevelsPerStage: Int = 5,

  /** How far above the province's strongest den the anchor stands. It first steps out at stage 3. */
  val anchorLevelsAboveDens: Int = 10,

  /** Share of its reservoir a rift loses with every crystal broken around its gate. */
  val crystalShare: Double = 0.05,

  /** Real minutes before a rift grows another crystal, up to one per stage it reached. */
  val crystalRegrowRealMinutes: Double = 10.0,

  /** A crystal's level for every stage of its rift: tougher the longer the rift stands. */
  val crystalLevelsPerStage: Int = 10,

  /** A rift's Potency against a seal: this much, and more for every stage it reached. */
  val sealPotencyBase: Int = 100,
  val sealPotencyPerStage: Int = 30,

  /** A Kindle adds this share of its reservoir to a rift and moves its clock on by [kindleRealMinutes]. */
  val kindleShare: Double = 0.05,
  val kindleRealMinutes: Double = 60.0,

  /** An Eternity Bulwark keeps a rift's seal window open this much longer, once per window. */
  val bulwarkRealMinutes: Double = 15.0,

  /** How near a knot an Order's rank-5 rite must be cast, in metres. Players call a knot a rift seed. */
  val seedReachMetres: Double = 60.0,

  /** Real hours Hold the Seed stops a knot's clock. */
  val seedHoldRealHours: Double = 8.0,
) {

  /** How far a rift of [phase] at [stage] pulls, in metres: a knot's radius, growing to the open one at stage 5. */
  fun pullRadiusOf(phase: StoredRift.Phase, stage: Int): Double {
    if (phase != StoredRift.Phase.OPEN) return knotRadiusMetres

    return knotRadiusMetres +
      (openRadiusMetres - knotRadiusMetres) * (stage - 1).coerceAtLeast(0) / (RiftLifecycle.STAGES - 1)
  }
}
