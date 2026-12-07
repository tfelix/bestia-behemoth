package net.bestia.zone.postal.office.upgrade

import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.crafting.repair.ecs.RepairSystem
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Counts the work on every post office upgrade somebody is working on. A worker who walks off, or whose office
 * rose or left its town, stops.
 */
@SpringComponent
class OfficeUpgradeSystem(
  private val upgrades: OfficeUpgradeService,
  private val labour: LabourLedger = LabourLedger(),
) : System {

  // Building work that goes on over time, next to the repairs it is copied from.
  override val phase = Phase.RECOVERY
  override val after = setOf(RepairSystem::class)

  override val reads: ComponentClassSet = setOf(
    Position::class, PropPose::class, StaticVisual::class, PlayerStructureIdentity::class, Dead::class
  )
  override val writes: ComponentClassSet = setOf(Upgrading::class)

  override fun update(world: World, deltaTime: Float) {
    val stopped = mutableListOf<EntityId>()

    world.query(Upgrading::class).each { workerId ->
      if (!work(world, workerId, get<Upgrading>(), deltaTime)) stopped += workerId
    }

    stopped.forEach { world.remove(it, Upgrading::class) }
  }

  /** @return false when the work is over, for whatever reason */
  private fun work(world: World, workerId: EntityId, upgrading: Upgrading, deltaTime: Float): Boolean {
    val officeId = upgrading.officeEntityId
    if (!world.isAlive(officeId) || world.has(workerId, Dead::class)) return false
    val entry = upgrades.officeOf(world, officeId) ?: return false
    if (!upgrades.mayWork(world, workerId, officeId, entry)) return false

    // Upgrading is building, and costs the stamina building does.
    labour.record(workerId, deltaTime)
    upgrading.unstoredSeconds += deltaTime
    val store = upgrading.unstoredSeconds >= STORE_EVERY_SECONDS
    if (store) upgrading.unstoredSeconds = 0f
    upgrades.work(entry, deltaTime, store)

    return true
  }

  private companion object {
    /** The work is stored now and then, so a restart loses at most this much of it. */
    const val STORE_EVERY_SECONDS = 10f
  }
}
