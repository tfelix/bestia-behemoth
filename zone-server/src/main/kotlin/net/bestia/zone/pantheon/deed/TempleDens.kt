package net.bestia.zone.pantheon.deed

import kotlin.math.hypot
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.pantheon.TempleTowns
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.alpha.AlphaDens
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * The dens of hunting beasts that trouble a temple town: an alpha could rise from them, and they lie close enough
 * that the priest asks for them to be hunted. A den counts for its nearest such town. Worked out once per world.
 */
@Component
class TempleDens(
  private val alphaDens: AlphaDens,
  private val temples: TempleTowns,
  private val worldService: WorldService,
  private val config: QuestgenConfig,
) {

  @Volatile
  private var cached: Map<Long, Troubled>? = null

  private val byDen: Map<Long, Troubled>
    get() = cached ?: synchronized(this) { cached ?: find().also { cached = it } }

  /** The town troubled by the den [denFeatureId], or null for a den no temple cares about. */
  fun townOf(denFeatureId: Long): Int? {
    return byDen[denFeatureId]?.town
  }

  fun isTroubling(town: Int): Boolean {
    return byDen.values.any { it.town == town }
  }

  /** Whether a beast killed at [position], in voxels, died close to its den. */
  fun isAtDen(denFeatureId: Long, position: Vec3L): Boolean {
    val den = byDen[denFeatureId] ?: return false
    val voxel = worldService.config.voxelSize

    return hypot(position.x * voxel - den.x, position.y * voxel - den.y) <= config.templeHuntKillReachMetres
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  private fun find(): Map<Long, Troubled> {
    return alphaDens.all.mapNotNull { den ->
      val (town, _) = temples.centres.entries
        .map { (town, at) -> town to hypot(at.x - den.at.x, at.y - den.at.y) }
        .filter { (_, metres) -> metres <= config.templeHuntDenReachMetres }
        .minByOrNull { (_, metres) -> metres }
        ?: return@mapNotNull null
      den.den.identity.featureId to Troubled(town, den.at.x, den.at.y)
    }.toMap()
  }

  /** In metres. */
  private class Troubled(val town: Int, val x: Double, val y: Double)
}
