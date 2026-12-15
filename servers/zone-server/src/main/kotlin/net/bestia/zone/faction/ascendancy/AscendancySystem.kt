package net.bestia.zone.faction.ascendancy

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.banishment.UnswornSystem
import net.bestia.zone.faction.covenant.CovenantStanding
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Gives a sworn master its Order's Ascendancy while it stands in a province the Order dominates, and everywhere in
 * the week after its Order met the Covenant.
 */
@Component
class AscendancySystem(
  private val influence: FactionInfluence,
  private val covenant: CovenantStanding,
  private val statusEffects: StatusEffectService,
) : System {
  override val phase = Phase.UPKEEP
  override val after = setOf(UnswornSystem::class)
  override val schedule: Schedule = Schedule.EverySeconds(5f)

  override val reads: ComponentClassSet = setOf(FactionMembership::class, Position::class)
  override val writes: ComponentClassSet = setOf(StatusEffects::class, IsStatusValueDirty::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(FactionMembership::class, Position::class).each { master ->
      val faction = get<FactionMembership>().faction
      val position = get<Position>()
      val ascendant = faction?.takeIf { covenant.isGloballyAscendant(it) || influence.dominantAt(position.x, position.y) == it }
      keep(world, master, ascendant)
    }
  }

  private fun keep(world: World, master: EntityId, ascendant: Faction?) {
    val effects = world.get(master, StatusEffects::class)
    for ((faction, status) in STATUS_OF) {
      val holds = effects?.hasEffect(status.id) == true
      when {
        faction == ascendant && !holds -> statusEffects.applyEffect(world, master, status, level = 1)
        faction != ascendant && holds -> statusEffects.removeEffect(world, master, status.id, RemovalReason.EXPIRED)
      }
    }
  }

  private companion object {
    val STATUS_OF = mapOf(
      Faction.CHAOS to StatusEffectId.CHAOS_ASCENDANCY,
      Faction.ETERNITY to StatusEffectId.ETERNITY_ASCENDANCY,
      Faction.CIRCLE to StatusEffectId.CIRCLE_ASCENDANCY,
    )
  }
}
