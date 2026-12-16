package net.bestia.worldgen.place

import net.bestia.worldgen.vector.Vec2d

/**
 * A named mountain top or hill.
 *
 * The name is a rendered string, like [PlaceRegion.name] and for the same reasons. What the name remembers is
 * kept beside it as indices, so a quest or a rumour can tell why a hill is called after somebody - and the
 * clue leads somewhere: to the tomb, the battlefield or the town it names.
 */
data class Summit(
  val position: Vec2d,

  /** Base height at the top, in metres, before vector features are stamped. */
  val height: Double,

  /** Height over the lowest ground two kilometres round, the sea surface at the least. */
  val relief: Double,

  val kind: SummitKind,

  val name: String,

  val nameSeed: Long,

  /** Index into `Culture.ALL` of the people who named it, or -1 where nobody lives near. */
  val cultureIndex: Int,

  /** `Chronicle.sites` index of the site the name remembers, or -1. */
  val namedForSite: Int = -1,

  /** `Chronicle.figures` index of the person the name remembers, or -1. */
  val namedForFigure: Int = -1,

  /** `Chronicle.settlements` index of the town the name remembers, or -1. */
  val namedForSettlement: Int = -1
)
