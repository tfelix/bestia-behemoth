package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.vector.Vec2d

/**
 * What a [TrailStyle] map is drawn from: ground fields plus the few vector features a hiker reads.
 *
 * A spike input. It is shaped by what the style needs rather than by `TileInputs`, so the look can be
 * iterated on a hand-built scene; an adapter from a generated world comes once the look is settled.
 * Coordinates are world metres, y north.
 */
class TrailScene(
  val seaLevel: Double,
  val elevation: (x: Double, y: Double) -> Double,

  /** Share of the ground under canopy, 0..1. The style decides where that adds up to a forest. */
  val treeDensity: (x: Double, y: Double) -> Double,

  /** 0..1; above one half the ground is a swamp. */
  val wetness: (x: Double, y: Double) -> Double,

  /** 0..1; above one half the ground lies under snow or ice all year. */
  val snow: (x: Double, y: Double) -> Double,

  /** 0..1; above one half the ground is bare sand: a beach or a desert. */
  val sand: (x: Double, y: Double) -> Double = { _, _ -> 0.0 },
  val lakes: List<Lake> = emptyList(),
  val rivers: List<River> = emptyList(),
  val ways: List<Way> = emptyList(),
  val settlements: List<Settlement> = emptyList(),
  val pois: List<Poi> = emptyList(),

  /** Real house footprints. Null makes the style set houses along the streets itself, for a scene drawn by hand. */
  val houses: List<House>? = null,
) {

  /** A house footprint: its long axis points along [bearing], a unit vector. */
  class House(val center: Vec2d, val bearing: Vec2d, val lengthMetres: Double, val widthMetres: Double)

  class Lake(val name: String?, val outline: List<Vec2d>)

  /** A river from source to mouth, with its width in metres at a fraction of the way along it. */
  class River(val name: String?, val course: List<Vec2d>, val widthMetres: (along: Double) -> Double) {

    companion object {

      /** A river widening evenly from source to mouth, for a scene drawn by hand. */
      fun tapering(name: String?, course: List<Vec2d>, sourceWidthMetres: Double, mouthWidthMetres: Double): River {
        return River(name, course) { sourceWidthMetres + (mouthWidthMetres - sourceWidthMetres) * it }
      }
    }
  }

  class Way(val kind: WayKind, val points: List<Vec2d>)

  enum class WayKind {
    /** A paved road between towns: a filled band between two lines. */
    MAJOR_ROAD,

    /** A street inside a settlement. */
    STREET,

    /** A track between farms and hamlets. */
    MINOR_ROAD,

    /** A footpath. */
    TRAIL
  }

  class Settlement(val name: String, val center: Vec2d, val kind: SettlementKind, val radiusMetres: Double)

  enum class SettlementKind { CITY, VILLAGE }

  class Poi(val name: String?, val at: Vec2d, val kind: PoiKind)

  enum class PoiKind { PEAK, PASS, HUT, VIEWPOINT, CHAPEL, RUIN, SPRING }
}
