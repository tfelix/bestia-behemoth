package net.bestia.zone.blackboard.transport

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.honor.PlayerKillHonorSystem
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.master.ecs.DeathWearSystem
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.courier.MailSackDropSystem
import net.bestia.zone.spawn.ecs.BestiaBagDropSystem
import net.bestia.zone.spawn.ecs.DeathSystem
import org.springframework.stereotype.Component as SpringComponent

/** A master who is killed drops the Transport crates it carries, while the rest of its bag stays with it. */
@SpringComponent
class CrateDropSystem(
  private val itemTemplates: ItemTemplateRegistry,
  private val transports: TransportCommissions,
  private val jobs: AsyncJobExecutor,
) : System {

  override val phase = Phase.DEATH
  override val after = setOf(
    DeathSystem::class, BestiaBagDropSystem::class, PlayerKillHonorSystem::class, MailSackDropSystem::class, DeathWearSystem::class,
  )
  override val reads: ComponentClassSet = setOf(Dead::class, Master::class, Position::class)
  override val writes: ComponentClassSet = setOf(Inventory::class)

  override fun update(world: World, deltaTime: Float) {
    val crateItemId = itemTemplates.idOf(TransportCommissions.CRATE) ?: return

    world.query(Dead::class, Master::class, Inventory::class).each { id ->
      val bag = get<Inventory>()
      val crates = bag.getItems().filter { it.itemId == crateItemId }.map { it.uniqueId }
      if (crates.isEmpty()) return@each
      val fellAt = world.get(id, Position::class)?.toVec3L() ?: return@each

      // Out of the live bag at once, so the next tick does not drop them again.
      crates.forEach(bag::removeByUniqueId)
      val masterId = get<Master>().masterId
      jobs.submit(masterId) { crates.forEach { transports.dropCrate(masterId, carrierBestiaId = null, it, fellAt) } }
    }
  }
}
