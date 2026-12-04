package net.bestia.zone.item.equip.effect

import net.bestia.zone.battle.GearWear
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.battle.damage.HitForm
import net.bestia.zone.battle.ecs.damage.LandedHits
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.util.EntityId
import java.util.Random
import org.springframework.stereotype.Component as SpringComponent

/**
 * What special gear does after a blow lands: a cursed piece may bite its own wearer back, and a piece that feeds on
 * kills heals its wearer. Reads the hits of the tick before, from [GearEffectHits].
 */
@SpringComponent
class GearEffectSystem(
  private val hits: GearEffectHits,
  private val statusEffects: StatusEffectService,
  private val gearWear: GearWear,
  private val random: Random = ThreadLocalRandomSource,
) : System {

  override val phase = Phase.ITEMS
  override val reads: ComponentClassSet = setOf(CombatStats::class)

  private sealed interface Outcome {
    val wearerId: EntityId

    class Bitten(override val wearerId: EntityId, val bite: GearBacklash.Bite) : Outcome
    class Healed(override val wearerId: EntityId, val percent: Int) : Outcome
  }

  override fun update(world: World, deltaTime: Float) {
    val outcomes = hits.drain().flatMap { hit -> outcomesOf(world, hit) }
    if (outcomes.isEmpty()) return

    // Between ticks, as the essence casts do: what the wearer's vitals and gear are now is not this system's to write.
    world.post {
      outcomes.filter { isAlive(it.wearerId) && !has(it.wearerId, Dead::class) }.forEach { outcome ->
        when (outcome) {
          is Outcome.Bitten -> bite(this, outcome.wearerId, outcome.bite)
          is Outcome.Healed -> heal(this, outcome.wearerId, outcome.percent)
        }
      }
    }
  }

  private fun outcomesOf(world: World, hit: LandedHits.LandedHit): List<Outcome> {
    val gear = world.get(hit.sourceId, CombatStats::class)?.values ?: return emptyList()

    return bitesOf(gear, hit) + listOfNotNull(healOf(gear, hit))
  }

  private fun bitesOf(gear: CombatValues, hit: LandedHits.LandedHit): List<Outcome> {
    if (hit.kind.form != HitForm.PHYSICAL) return emptyList()

    return gear.gearBacklashes
      .filter { random.nextInt(PERMILLE) < it.chancePermille }
      .map { Outcome.Bitten(hit.sourceId, it.bite) }
  }

  private fun healOf(gear: CombatValues, hit: LandedHits.LandedHit): Outcome? {
    if (gear.killHealPercent <= 0 || !GearEffectHits.isKill(hit)) return null

    return Outcome.Healed(hit.sourceId, gear.killHealPercent)
  }

  private fun bite(world: World, wearerId: EntityId, bite: GearBacklash.Bite) {
    when (bite) {
      is GearBacklash.Bite.Status -> statusEffects.applyEffect(
        world, wearerId, bite.effect.id, level = 1, durationSeconds = bite.seconds, pricePaid = true
      )
      is GearBacklash.Bite.ManaLoss -> world.get(wearerId, Mana::class)?.let { mana ->
        mana.current -= mana.current * bite.percentOfCurrent / 100
      }
      is GearBacklash.Bite.WeaponWear -> gearWear.wearWeapon(world, wearerId, bite.points)
    }
  }

  private fun heal(world: World, wearerId: EntityId, percent: Int) {
    val health = world.get(wearerId, Health::class) ?: return
    health.current = (health.current + health.max * percent / 100).coerceAtMost(health.max)
  }

  private companion object {
    const val PERMILLE = 1000
  }
}
