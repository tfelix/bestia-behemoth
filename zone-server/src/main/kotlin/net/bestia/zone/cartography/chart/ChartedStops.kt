package net.bestia.zone.cartography.chart

import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.ClientWorldContract
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkStreamConfig
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.math.abs
import kotlin.math.max

/**
 * A stop set on the map has to lie on ground the master's charts show; the way between stops may leave it.
 *
 * Steering by hand is free: a stop close enough to the moving entity that the player could have clicked it in
 * the world, within the chunks streamed around it, is never checked. So a player can always walk out of their
 * charts, one click at a time, but cannot plan a route into fog.
 */
@Component
class ChartedStops(
  private val heldCharts: HeldCharts,
  private val worldService: WorldService,
  streamConfig: ChunkStreamConfig,
) {

  private val handReachTiles = (streamConfig.viewRadiusChunks + streamConfig.releaseMarginChunks).toLong() *
    ClientWorldContract.CHUNK_SIZE

  /**
   * In the game: whether every stop of [mover]'s journey is in hand reach or on the charts of the master
   * [masterEntityId]. Read-only, on the tick.
   */
  fun areCharted(world: World, mover: EntityId, masterEntityId: EntityId, stops: List<Vec3L>): Boolean {
    val from = world.get(mover, Position::class)?.toVec3L() ?: return false
    val wrap = WorldWrap(worldService.config)
    val far = stops.filterNot { isInHandReach(wrap, from, it) }
    if (far.isEmpty()) return true

    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return false
    val voxel = worldService.config.voxelSize
    return far.all { heldCharts.isCharted(world, masterEntityId, masterId, it.x * voxel, it.y * voxel) }
  }

  /** From the companion app, where nothing is steered by hand: every stop has to be on [coverage]. */
  fun areCharted(coverage: Coverage, stops: List<Vec3L>): Boolean {
    val voxel = worldService.config.voxelSize
    return stops.all { coverage.contains(it.x * voxel, it.y * voxel) }
  }

  private fun isInHandReach(wrap: WorldWrap, from: Vec3L, to: Vec3L): Boolean {
    val dx = abs(wrap.deltaX(from.x.toDouble(), to.x.toDouble()))
    val dy = abs(wrap.deltaY(from.y.toDouble(), to.y.toDouble()))

    return max(dx, dy) <= handReachTiles
  }
}
