package net.bestia.zone.world.stream

import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.Recipients
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

@Component
class InterestRecipients(
  private val entityAudience: EntityAudience,
  private val entityAOIService: EntityAOIService,
  private val playerAOIService: ActivePlayerAOIService,
  private val interestRange: InterestRange,
) : Recipients {

  override fun observersOf(world: World, entityId: EntityId): Set<AccountId> {
    return entityAudience.of(world, entityId)
  }

  /** Positions come from the interest index, not from components, so a caller declares no read of its own for them. */
  override fun nearbyObserversOf(world: World, entityId: EntityId, sourceEntityId: EntityId): Set<AccountId> {
    val observers = entityAudience.of(world, entityId)
    if (observers.isEmpty()) return observers
    val at = entityAOIService.positionOf(entityId) ?: return observers

    val sourceOwner = entityAudience.ownerOf(world, sourceEntityId)
    val owner = entityAudience.ownerOf(world, entityId)

    return observers.filterTo(HashSet()) { it == owner || it == sourceOwner || !isFar(it, at) }
  }

  private fun isFar(accountId: AccountId, from: Vec3L): Boolean {
    val at = playerAOIService.positionOf(accountId) ?: return false
    val dx = at.x - from.x
    val dy = at.y - from.y

    return dx * dx + dy * dy > EFFECT_RANGE_METRES * EFFECT_RANGE_METRES
  }

  override fun inRangeOf(pos: Vec3L): Set<AccountId> {
    return playerAOIService.queryEntitiesInCube(pos, interestRange.cubeEdge)
  }

  private companion object {
    /** Past this a damage number is too small on screen to read. */
    const val EFFECT_RANGE_METRES = 64L
  }
}
