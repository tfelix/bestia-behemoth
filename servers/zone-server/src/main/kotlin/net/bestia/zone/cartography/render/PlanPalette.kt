package net.bestia.zone.cartography.render

import net.bestia.worldgen.civ.DistrictKind
import net.bestia.worldgen.civ.RoadClass
import net.bestia.worldgen.render.Colors

/**
 * Tones for the settlement plan: quarters, roofs, streets, walls, water.
 *
 * A separate table from [AtlasPalette] rather than an extension of it, because the two styles need opposite
 * things from a palette. An atlas keeps land and sea within a few percent of each other so the ink carries the
 * picture; a plan has almost no ink and has to distinguish a market from a slum from a park, so its whole job
 * is hue. Sharing one table would mean every change to the world map's restraint fighting every change to the
 * town map's legibility.
 *
 * Built-up ground is pale, warm yard and paving, so the coloured roofs carry the town. Quarters differ only a
 * little in value, never in chroma, so a plan of thirty quarters does not read as a chart.
 */
class PlanPalette(
  /** Open country outside the built-up area. */
  val ground: Int,

  /** Water: the one thing on a plan allowed a real colour. */
  val water: Int,

  /** Bank and channel line. A shade of the water, never the building outline: a river is not a building. */
  val waterEdge: Int,

  /** Street surface. Drawn as a wide pale stroke, which is what makes a street read as a gap. */
  val street: Int,

  /** The dashed line of a track between fields. */
  val fieldTrack: Int,

  /** Building outline, and the darkest tone on the plan. */
  val outline: Int,

  /** Town wall and gates: heavier than any building. */
  val wall: Int,

  /** Woodland and parks. */
  val green: Int,

  /** Worked ground: ploughland, and the hedge line around it. */
  val field: Int,
  val fieldEdge: Int,

  /** Label ink. */
  val ink: Int
) {

  /** A country road's surface: yellow for the paved one, as a hiking map has it, and paler the lighter the way. */
  fun roadTone(roadClass: RoadClass): Int {
    return when (roadClass) {
      RoadClass.COBBLED -> Colors.rgb(246, 201, 79)
      RoadClass.DIRT_ROAD -> Colors.rgb(236, 214, 150)
      RoadClass.TRAIL -> Colors.rgb(226, 214, 184)
    }
  }

  /**
   * The fill a quarter gets.
   *
   * Farmland and park stay nearest the open country tone; the built quarters are yards between roofs, the
   * market square palest because it is open paving.
   */
  fun districtTone(kind: DistrictKind): Int = when (kind) {
    DistrictKind.FARMLAND -> Colors.rgb(206, 204, 178)
    DistrictKind.PARK -> Colors.rgb(176, 190, 156)
    DistrictKind.SLUM -> Colors.rgb(204, 196, 168)
    DistrictKind.RESIDENTIAL -> Colors.rgb(212, 202, 174)
    DistrictKind.CRAFT -> Colors.rgb(202, 190, 162)
    DistrictKind.MARKET -> Colors.rgb(220, 212, 190)
    DistrictKind.PATRICIATE -> Colors.rgb(208, 202, 180)
    DistrictKind.CIVIC -> Colors.rgb(214, 208, 190)
    DistrictKind.MILITARY -> Colors.rgb(196, 190, 172)
    DistrictKind.GATE -> Colors.rgb(200, 194, 176)
    DistrictKind.CITADEL -> Colors.rgb(192, 186, 170)
  }

  companion object {

    /** Slate and stone, as in the reference plate. */
    val SLATE = PlanPalette(
      ground = Colors.rgb(206, 208, 190),
      water = Colors.rgb(150, 174, 186),
      waterEdge = Colors.rgb(112, 140, 158),
      street = Colors.rgb(238, 238, 230),
      fieldTrack = Colors.rgb(120, 96, 62),
      outline = Colors.rgb(54, 58, 70),
      wall = Colors.rgb(44, 46, 54),
      green = Colors.rgb(126, 148, 112),
      // Between the open-country tone and the built quarters, because that is what worked ground is: a
      // field has to read as used without competing with the town standing in the middle of it.
      field = Colors.rgb(196, 186, 156),
      fieldEdge = Colors.rgb(158, 152, 126),
      ink = Colors.rgb(124, 40, 40)
    )
  }
}
