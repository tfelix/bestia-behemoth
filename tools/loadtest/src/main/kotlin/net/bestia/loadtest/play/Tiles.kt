package net.bestia.loadtest.play

import net.bestia.protocol.Vec3OuterClass.Vec3
import kotlin.math.hypot

/** Distances on the ground. One tile is one metre, and height does not count, as in the zone's own reach checks. */
object Tiles {

  fun at(x: Long, y: Long, z: Long): Vec3 {
    return Vec3.newBuilder().setX(x).setY(y).setZ(z).build()
  }

  fun metresBetween(one: Vec3, other: Vec3): Double {
    return hypot((one.x - other.x).toDouble(), (one.y - other.y).toDouble())
  }

  /** The tiles from [from] to [to], without [from] itself. */
  fun straightLine(from: Vec3, to: Vec3, stopWithin: Int, limit: Int): List<Vec3> {
    val steps = ArrayList<Vec3>()
    var tile = from
    while (metresBetween(tile, to) >= stopWithin + 1 && steps.size < limit) {
      tile = at(
        tile.x + java.lang.Long.signum(to.x - tile.x),
        tile.y + java.lang.Long.signum(to.y - tile.y),
        from.z
      )
      steps.add(tile)
    }
    return steps
  }
}
