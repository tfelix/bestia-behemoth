package net.bestia.zone.blackboard.transport

import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Using a Transport crate (`items.yml` id 820) breaks it open where its holder stands. */
@Component
class CommissionCrateScript(
  private val transports: TransportCommissions,
  private val masters: MasterEntityResolver,
  private val jobs: AsyncJobExecutor,
) : ItemScript {

  override val itemId = 820L

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    return false
  }

  override fun executeHeld(world: World, userId: EntityId, args: ScriptArgs, uniqueId: Long): Boolean {
    val masterEntityId = masters.masterEntityOf(world, userId) ?: return false
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return false
    val at = world.get(userId, Position::class)?.toVec3L() ?: return false

    jobs.submit(masterId) { transports.breakOpen(masterId, uniqueId, at) }

    return true
  }
}
