package net.bestia.zone.doomsday.destroyer

import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.doomsday.DoomAvatarFall
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.creature.EventOrderHandler
import org.springframework.stereotype.Component

/** The Destroyer's `DESTROYER` status and the health that goes with it, set on the node that simulates it. */
@Component
class DestroyerStrength(
  private val config: DestroyerConfig,
  private val statusEffects: StatusEffectService,
) : EventOrderHandler<DestroyerStrength.Grow> {

  /** It razed a town, or stands up as the Avatar of the Last Stand. */
  class Grow(val fromStack: Int, val toStack: Int, val asAvatar: Boolean = false)

  override val takes = Grow::class

  override fun carryOut(world: World, creature: EntityId?, order: Grow) {
    val id = creature ?: return
    val baseHp = (world.get(id, Health::class)?.max ?: 1) / hpMultiplierOf(order.fromStack)
    empower(world, id, order.toStack, baseHp)
    if (order.asAvatar) world.add(id, avatarTag())
  }

  /** Its status at [stack], and its health grown to match, full. */
  fun empower(world: World, id: EntityId, stack: Int, baseHp: Int) {
    statusEffects.applyEffect(world, id, StatusEffectId.DESTROYER, level = stack)
    world.get(id, Health::class)?.let { health ->
      health.max = baseHp * hpMultiplierOf(stack)
      health.current = health.max
    }
  }

  fun avatarTag(): EventCreature {
    return EventCreature(DoomAvatarFall.EVENT, DestroyerFall.AVATAR_SUBJECT)
  }

  private fun hpMultiplierOf(stack: Int): Int {
    return config.hpMultiplier + config.hpMultiplierPerTown * (stack - 1)
  }
}
