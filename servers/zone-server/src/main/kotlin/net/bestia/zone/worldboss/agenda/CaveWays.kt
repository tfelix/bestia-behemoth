package net.bestia.zone.worldboss.agenda

import net.bestia.worldgen.karst.CaveChannels
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.MarkerFeature
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.world.stream.ChunkCoords

/**
 * The way from the back of a cave into the open. The galleries of a cave all fan out from one place, and one of
 * them reaches daylight, so the way leads back along one gallery and out along the other.
 */
object CaveWays {

  /** @return null when no gallery passes [lair], or none of its cave comes out */
  fun out(generated: GeneratedWorld, lair: Vec2d): GroundRoute? {
    val features = generated.world.features.all()
    val galleries = features.filter { it.kind == FeatureKind.CAVE_PASSAGE }.filterIsInstance<MarkerFeature>()
    val own = galleries.minByOrNull { it.centerline.project(lair).distance } ?: return null

    val mouth = features.filter { it.kind == FeatureKind.CAVE_ENTRANCE }.filterIsInstance<PointMarker>()
      .firstOrNull { it.attribute(CaveChannels.SYSTEM).toInt() == systemOf(own) } ?: return null
    val exit = galleries.filter { systemOf(it) == systemOf(own) }
      .minBy { it.centerline.points.last().distanceTo(mouth.position) }

    val from = own.centerline.points.indices.minBy { own.centerline.points[it].distanceTo(lair) }
    val toMouth = if (exit === own) {
      walk(generated, own, from..own.centerline.points.lastIndex)
    } else {
      walk(generated, own, from downTo 0) + walk(generated, exit, 1..exit.centerline.points.lastIndex)
    }

    return GroundRoute(toMouth)
  }

  private fun walk(generated: GeneratedWorld, gallery: MarkerFeature, stations: IntProgression): List<GroundRoute.Point> {
    val table = requireNotNull(gallery.stations) { "A cave passage has no stations" }
    val floor = table.channel(CaveChannels.FLOOR)
    val metres = generated.config.voxelSize

    return stations.map { station ->
      val at = gallery.centerline.points[station]
      val z = ChunkCoords.standingZ(generated.config, table.valueAt(floor, station))
      GroundRoute.Point((at.x / metres).toLong(), (at.y / metres).toLong(), z)
    }
  }

  private fun systemOf(gallery: MarkerFeature): Int? {
    val table = gallery.stations ?: return null

    return table.valueAt(table.channel(CaveChannels.SYSTEM), 0).toInt()
  }
}
