package net.bestia.zone.postal.courier

import net.bestia.zone.ai.domain.bestia.MailCourier
import net.bestia.zone.ai.domain.bestia.MailRun
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The post's side of a bestia under COURIER orders: its sacks lead it to their office, else the office in its area
 * is where it takes sacks. It takes and hands in by the route board's rules, and its master answers for it.
 */
@Component
class BestiaMailRuns(
  private val couriers: CourierService,
  private val offices: PostOffices,
  private val templates: ItemTemplateRegistry,
  private val masters: MasterEntityResolver,
  private val jobs: AsyncJobExecutor,
) : MailCourier {

  override val reads: ComponentClassSet =
    setOf(OwnedBestia::class, Inventory::class, CarryCapacity::class, Level::class, StatusEffects::class)
  override val writes: ComponentClassSet = emptySet()

  override fun runFor(world: World, bestiaId: EntityId, area: WorkArea): MailRun? {
    if (world.get(bestiaId, OwnedBestia::class) == null) return null

    return deliveryOf(world, bestiaId) ?: officeIn(area)
  }

  override fun work(world: World, bestiaId: EntityId, run: MailRun) {
    val owner = world.get(bestiaId, OwnedBestia::class) ?: return
    val office = offices.officeOf(run.office) ?: return
    val bag = world.get(bestiaId, Inventory::class) ?: return
    val capacity = world.get(bestiaId, CarryCapacity::class) ?: return
    val level = world.get(bestiaId, Level::class)?.level ?: 1
    val courier = CourierService.Courier(owner.masterId, bestiaId, capacity.max - bag.totalWeight, level, owner.playerBestiaId)

    if (run.delivers) {
      jobs.submit(owner.masterId) { couriers.deliver(courier, office) }
      return
    }
    if (isStruckOff(world, owner.masterId)) return
    jobs.submit(owner.masterId) { couriers.takeBestFor(courier, office) }
  }

  private fun deliveryOf(world: World, bestiaId: EntityId): MailRun? {
    val sackItemId = templates.idOf(CourierService.MAIL_SACK) ?: return null
    val sacks = world.get(bestiaId, Inventory::class)?.getItems().orEmpty().filter { it.itemId == sackItemId }
    val destination = sacks.firstNotNullOfOrNull { couriers.destinationOfSack(it.uniqueId) } ?: return null
    val door = offices.doorOf(destination) ?: return null

    return MailRun(destination, door, delivers = true)
  }

  private fun officeIn(area: WorkArea): MailRun? {
    return offices.openOffices()
      .mapNotNull { office -> offices.doorOf(office.settlement)?.let { MailRun(office.settlement, it, delivers = false) } }
      .filter { area.contains(it.at) }
      .minByOrNull { it.at.distance(area.center) }
  }

  /** A master answers for its bestias: struck off, none of them takes mail. Checked while the master is in the world. */
  private fun isStruckOff(world: World, masterId: Long): Boolean {
    val masterEntityId = masters.playedMasterEntityOf(masterId) ?: return false

    return world.get(masterEntityId, StatusEffects::class)?.hasEffect(StatusEffectId.STRUCK_OFF.id) == true
  }
}
