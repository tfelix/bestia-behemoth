package net.bestia.zone.doomsday.destroyer

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.worldgen.voxel.PropId
import net.bestia.zone.prop.PropRemoval
import net.bestia.zone.prop.WorldObjectDivergenceRegistry
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.creature.EventOrderHandler
import org.springframework.stereotype.Component

/** Breaks the seal crystal the Destroyer walks out of, on the node that simulates it: only there it can stand. */
@Component
class SealBreaking(
  private val removal: PropRemoval,
  private val residency: WorldObjectResidencyService,
  private val divergence: WorldObjectDivergenceRegistry,
  private val worldService: WorldService,
) : EventOrderHandler<SealBreaking.Break> {

  class Break(val propId: Long)

  override val takes = Break::class

  override fun carryOut(world: World, creature: EntityId?, order: Break) {
    val goneForGood = divergence.of(order.propId)?.let { it.resumeAt == null } == true
    if (goneForGood) {
      return
    }
    val chunkSize = worldService.config.chunkSize.toLong()
    val chunkX = Math.floorDiv(PropId.cellXOf(order.propId), chunkSize).toInt()
    val chunkY = Math.floorDiv(PropId.cellYOf(order.propId), chunkSize).toInt()
    val resident = residency.entitiesIn(chunkX, chunkY).firstOrNull { entity ->
      world.get(entity, WorldObjectIdentity::class)?.propId == order.propId
    }
    if (resident != null) {
      removal.removed(world, resident, PropRemoval.Cause.GONE_FOR_GOOD)
    } else {
      removal.removedUnseen(order.propId, StaticEntityKind.FIXTURE_SEAL_CRYSTAL, PropRemoval.Cause.GONE_FOR_GOOD)
    }
  }
}
