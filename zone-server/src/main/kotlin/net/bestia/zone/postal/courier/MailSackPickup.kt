package net.bestia.zone.postal.courier

import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.GroundItemStack
import net.bestia.zone.item.ecs.GroundPickupRule
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Picking up a fallen mail sack takes over its delivery, under the route board's rules: a master or an owned bestia
 * that is not struck off, can carry it and is not far below the road's danger. The sack stays sealed, so this is not stealing.
 */
@Component
class MailSackPickup(
  private val itemTemplates: ItemTemplateRegistry,
  private val couriers: CourierService,
  private val jobs: AsyncJobExecutor,
) : GroundPickupRule {

  override val reads: ComponentClassSet =
    setOf(GroundItemStack::class, Master::class, OwnedBestia::class, StatusEffects::class, Level::class)
  override val writes: ComponentClassSet = emptySet()

  override fun mayPickUp(world: World, looter: EntityId, stack: EntityId): Boolean {
    val sackId = sackOf(world, stack) ?: return true
    if (ItemOwner.of(world, looter) == null) return false
    val level = world.get(looter, Level::class)?.level ?: 1
    if (!RouteLevel.mayCarry(level, couriers.dangerOfFallenSack(sackId))) return false

    return world.get(looter, StatusEffects::class)?.hasEffect(StatusEffectId.STRUCK_OFF.id) != true
  }

  override fun onPickUp(world: World, looter: EntityId, stack: EntityId) {
    val sackId = sackOf(world, stack) ?: return
    val carrier = ItemOwner.of(world, looter) ?: return

    jobs.submit(carrier.masterId) { couriers.takeOver(sackId, carrier.masterId, carrier.playerBestiaId) }
  }

  private fun sackOf(world: World, stack: EntityId): Long? {
    val ground = world.get(stack, GroundItemStack::class) ?: return null

    return ground.uniqueId.takeIf { ground.itemId == itemTemplates.idOf(CourierService.MAIL_SACK) }
  }
}
