package net.bestia.zone.postal.courier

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
import net.bestia.zone.spawn.ecs.BestiaBagDropSystem
import net.bestia.zone.spawn.ecs.DeathSystem
import org.springframework.stereotype.Component as SpringComponent

/**
 * A bestia carrying mail that is killed drops its sacks before its bag drops as kill loot, so the seal keeps them,
 * as it does for a master's.
 */
@SpringComponent
class BestiaMailSackDropSystem(
  private val itemTemplates: ItemTemplateRegistry,
  private val couriers: CourierService,
  private val jobs: AsyncJobExecutor,
) : System {

  override val phase = Phase.DEATH
  override val after = setOf(DeathSystem::class)
  override val before = setOf(BestiaBagDropSystem::class)
  override val reads: ComponentClassSet = setOf(Dead::class, OwnedBestia::class, Position::class)
  override val writes: ComponentClassSet = setOf(Inventory::class)

  override fun update(world: World, deltaTime: Float) {
    val sackItemId = itemTemplates.idOf(CourierService.MAIL_SACK) ?: return

    world.query(Dead::class, OwnedBestia::class, Inventory::class).each { id ->
      val bag = get<Inventory>()
      val sacks = bag.getItems().filter { it.itemId == sackItemId }.map { it.uniqueId }
      if (sacks.isEmpty()) return@each
      val fellAt = world.get(id, Position::class)?.toVec3L() ?: return@each

      sacks.forEach(bag::removeByUniqueId)
      val owner = get<OwnedBestia>()
      jobs.submit(owner.masterId) { couriers.dropSacks(owner.masterId, sacks, fellAt, owner.playerBestiaId) }
    }
  }
}
