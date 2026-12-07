package net.bestia.zone.blackboard.transport

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.courier.BestiaMailSackDropSystem
import net.bestia.zone.spawn.ecs.BestiaBagDropSystem
import net.bestia.zone.spawn.ecs.DeathSystem
import org.springframework.stereotype.Component as SpringComponent

/**
 * A working bestia that is killed drops its Transport crates where it fell, before its bag drops as kill loot: the
 * crate stays sealed and its own, so its master's side may take it on again.
 */
@SpringComponent
class BestiaCrateDropSystem(
  private val itemTemplates: ItemTemplateRegistry,
  private val transports: TransportCommissions,
  private val jobs: AsyncJobExecutor,
) : System {

  override val phase = Phase.DEATH
  // Both take sealed goods out of a dying bestia's bag. Their order does not matter, but the scheduler needs one.
  override val after = setOf(DeathSystem::class, BestiaMailSackDropSystem::class)
  override val before = setOf(BestiaBagDropSystem::class)
  override val reads: ComponentClassSet = setOf(Dead::class, OwnedBestia::class, Position::class)
  override val writes: ComponentClassSet = setOf(Inventory::class)

  override fun update(world: World, deltaTime: Float) {
    val crateItemId = itemTemplates.idOf(TransportCommissions.CRATE) ?: return

    world.query(Dead::class, OwnedBestia::class, Inventory::class).each { id ->
      val bag = get<Inventory>()
      val crates = bag.getItems().filter { it.itemId == crateItemId }.map { it.uniqueId }
      if (crates.isEmpty()) return@each
      val fellAt = world.get(id, Position::class)?.toVec3L() ?: return@each

      crates.forEach(bag::removeByUniqueId)
      val owner = get<OwnedBestia>()
      jobs.submit(owner.masterId) { crates.forEach { transports.dropCrate(owner.masterId, owner.playerBestiaId, it, fellAt) } }
    }
  }
}
