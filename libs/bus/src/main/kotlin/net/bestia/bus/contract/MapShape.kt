package net.bestia.bus.contract

import com.fasterxml.jackson.annotation.JsonTypeInfo

/** The outline of a [MapMarker], in metres east and north like [MapPoint]. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
sealed interface MapShape {

  fun bounds(): MapBounds

  data class Circle(val east: Double, val north: Double, val radius: Double) : MapShape {
    override fun bounds(): MapBounds {
      return MapBounds(east - radius, north - radius, east + radius, north + radius)
    }
  }

  /**
   * A closed outline; the last point joins the first. Simplification keeps the [pinned] points (indices into
   * [points]), so outlines that pin the ends of a stretch they share keep sharing it exactly.
   */
  data class Polygon(val points: List<MapPoint>, val pinned: List<Int> = emptyList()) : MapShape {
    init {
      require(points.size >= 3) { "A polygon needs three points, got ${points.size}" }
      require(pinned.all { it in points.indices }) { "Pinned points outside the polygon: $pinned" }
    }

    override fun bounds(): MapBounds {
      return MapBounds(
        points.minOf { it.east }, points.minOf { it.north }, points.maxOf { it.east }, points.maxOf { it.north },
      )
    }

    /** Without the points closer than [tolerance] metres to the line their neighbours draw. */
    fun simplified(tolerance: Double): Polygon {
      val result = PolygonSimplifier.simplify(points, pinned, tolerance)
      return Polygon(result.points, result.pinned)
    }
  }
}
