package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Raises the fallen idol of a ruined town for good: it is stored, and it stands up wherever it is in the world now. */
@Service
class IdolRaising(
  private val raised: RaisedIdols,
  private val furnishings: TempleFurnishings,
  private val residency: WorldObjectResidencyService,
  private val worldService: WorldService,
  private val world: WorldView,
) {

  /** @return false when the idol of [ruin] stood already */
  @Transactional
  fun raise(ruin: Int): Boolean {
    if (!raised.record(ruin)) return false

    afterCommit { world.post { standUp(this, ruin) } }

    return true
  }

  /** A column nobody holds has no idol in the world; it is served standing when it is held again. Tick thread. */
  private fun standUp(world: World, ruin: Int) {
    val idol = furnishings.idolOfRuin(ruin) ?: return
    val chunkSize = worldService.config.chunkSize.toLong()
    val fallen = residency.entitiesIn(Math.floorDiv(idol.position.x, chunkSize).toInt(), Math.floorDiv(idol.position.y, chunkSize).toInt())
      .firstOrNull { world.get(it, StaticVisual::class)?.kind == StaticEntityKind.FALLEN_IDOL && world.get(it, PropPose::class)?.position == idol.position }
      ?: return

    residency.swap(world, fallen, idol)
  }
}
