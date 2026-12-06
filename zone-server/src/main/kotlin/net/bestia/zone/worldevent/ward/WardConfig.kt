package net.bestia.zone.worldevent.ward

import org.springframework.boot.context.properties.ConfigurationProperties

/** How an Eternity ward pillar draws the land's mana, when it is full and what emptying it gives. */
@ConfigurationProperties("world-events.ward")
data class WardConfig(

  /** How far a ward pulls, and how near another ward may stand, in metres. */
  val radiusMetres: Double = 300.0,

  /** A ward never draws a spot below this density: Stirring. */
  val floorDensity: Double = 0.35,

  /** Share of a cell's mana above [floorDensity] a ward pulls in per real minute, at its centre. */
  val pullPerMinute: Double = 0.0005,

  /** A ward is full when it holds what lowering every cell of its circle by this much would give. */
  val capacityDensity: Double = 0.10,

  /** Bestia days a full ward stands before it breaks and spills. */
  val fullBestiaDays: Double = 1.0,

  /** Mana Crystals a full ward gives when it is emptied. */
  val crystalsWhenFull: Int = 20,

  /** How near its pillar a caster stands to empty a ward, in voxels. */
  val reachVoxels: Long = 3,
)
