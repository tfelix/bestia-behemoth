package net.bestia.zone.world.stream

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Service

/** Generates the ground a player is about to enter the world on, on the thread that is putting them there. */
@Service
class ArrivalGroundLoader(
  private val world: WorldView,
  private val chunkService: ChunkService,
) {

  /** Call it outside every world scope: the generation takes long, and the tick must not wait for it. */
  fun load(at: Vec3L) {
    val isCold = world.read { chunkService.isReady && !chunkService.isArrivalReady(at) }
    if (!isCold) return

    val ground = try {
      chunkService.makeArrivalGround(at)
    } catch (e: RuntimeException) {
      LOG.warn(e) { "The ground at $at could not be made ready; the tick generates it" }
      return
    }

    // In a scope for the chunk caches, which belong to the tick like the world does.
    world.read { chunkService.takeArrivalGround(ground) }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
