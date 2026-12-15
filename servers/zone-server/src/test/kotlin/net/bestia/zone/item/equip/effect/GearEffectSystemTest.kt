package net.bestia.zone.item.equip.effect

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.FixedRandom
import net.bestia.zone.battle.GearWear
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.battle.damage.HitReach
import net.bestia.zone.battle.ecs.damage.LandedHits
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.battle.status.scripts.Stun
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random

class GearEffectSystemTest {

  private val world = testWorld()
  private val hits = GearEffectHits()
  private val gearWear = mockk<GearWear>(relaxed = true)

  private val definitions = StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() }
  private val statusEffects = StatusEffectService(
    definitions, StatusEffectScriptRegistry(listOf(Stun(mockk(relaxed = true)))), FixedRandom(0f)
  )

  /** Always rolls 14 of 1000: a 1.5% backlash bites, a 1.4% one does not. */
  private val rolls = mockk<Random> { every { nextInt(1000) } returns 14 }

  private val system = GearEffectSystem(hits, statusEffects, gearWear, rolls)

  @Test
  fun `a cursed blade stuns its own wielder, past an immunity to debuffs`() {
    val wielder = wearing(CombatValues.OBJECT_BASELINE.copy(gearBacklashes = listOf(STUN), immuneToDebuffs = true))

    land(source = wielder, target = dummy(), HitKind.physical(HitReach.MELEE))
    tick()

    assertTrue(world.get(wielder, StatusEffects::class)?.hasEffect(StatusEffectId.STUN.id) == true)
  }

  @Test
  fun `a spell, or a roll above the chance, bites nobody`() {
    val caster = wearing(CombatValues.OBJECT_BASELINE.copy(gearBacklashes = listOf(STUN)))
    val lucky = wearing(CombatValues.OBJECT_BASELINE.copy(gearBacklashes = listOf(STUN.copy(chancePermille = 14))))

    land(source = caster, target = dummy(), HitKind.magic())
    land(source = lucky, target = dummy(), HitKind.physical(HitReach.MELEE))
    tick()

    assertFalse(world.get(caster, StatusEffects::class)?.hasEffect(StatusEffectId.STUN.id) == true)
    assertFalse(world.get(lucky, StatusEffects::class)?.hasEffect(StatusEffectId.STUN.id) == true)
  }

  @Test
  fun `a hollow ring drains a share of the mana, and a splitting axe wears itself`() {
    val ring = wearing(CombatValues.OBJECT_BASELINE.copy(gearBacklashes = listOf(GearBacklash(15, GearBacklash.Bite.ManaLoss(10)))), Mana(80, 100))
    val axe = wearing(CombatValues.OBJECT_BASELINE.copy(gearBacklashes = listOf(GearBacklash(15, GearBacklash.Bite.WeaponWear(5)))))

    land(source = ring, target = dummy(), HitKind.physical(HitReach.MELEE))
    land(source = axe, target = dummy(), HitKind.physical(HitReach.MELEE))
    tick()

    assertEquals(72, world.get(ring, Mana::class)!!.current)
    verify { gearWear.wearWeapon(world, axe, 5) }
  }

  @Test
  fun `a kill heals a share of the wielder's max HP, and a blow that kills nothing heals none`() {
    val cleaver = wearing(CombatValues.OBJECT_BASELINE.copy(killHealPercent = 3), Health(50, 100))

    land(source = cleaver, target = dummy(), HitKind.physical(HitReach.MELEE), healthAfter = 10)
    tick()
    assertEquals(50, world.get(cleaver, Health::class)!!.current)

    land(source = cleaver, target = dummy(), HitKind.physical(HitReach.MELEE), healthAfter = 0)
    tick()
    assertEquals(53, world.get(cleaver, Health::class)!!.current)
  }

  private fun wearing(values: CombatValues, vararg vitals: Component): EntityId = world.createEntity { id ->
    add(id, CombatStats(values))
    vitals.forEach { add(id, it) }
  }

  private fun dummy(): EntityId = world.createEntity { }

  private fun land(source: EntityId, target: EntityId, kind: HitKind, healthAfter: Int = 90) {
    hits.landed(LandedHits.LandedHit(target, source, healthBefore = 100, healthAfter = healthAfter, maxHealth = 100, kind))
  }

  private fun tick() {
    system.update(world, 0.05f)
    world.runPostedUntil(System.nanoTime() + POSTED_NANOS)
  }

  private companion object {
    const val POSTED_NANOS = 1_000_000_000L
    val STUN = GearBacklash(15, GearBacklash.Bite.Status(StatusEffectId.STUN, 1.0))
  }
}
