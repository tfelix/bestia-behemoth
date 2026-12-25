package net.bestia.zone.battle.ecs.exp

import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.level.LevelUpExperienceCalculator
import net.bestia.zone.battle.ecs.level.LevelUpListener
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.ecs.status.RefillVitals
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GainExpSystemTest {

  private val writeBehind = mockk<EntityWriteBehind>(relaxed = true)
  private val levelUps = mockk<LevelUpListener>(relaxed = true)
  private val world = testWorld(systems = listOf(GainExpSystem(LevelUpExperienceCalculator(), writeBehind, listOf(levelUps))))

  private fun World.masterGaining(masterId: Long, exp: Int): EntityId {
    return createEntity { id ->
      add(id, Master(masterId, "Tester $masterId"))
      add(id, Exp(0, 1_000))
      add(id, Level(1))
      add(id, GainExp(exp))
    }
  }

  @Test
  fun `gains are handed to the write-behind once for all masters`() {
    val first = world.masterGaining(masterId = 1L, exp = 10)
    val second = world.masterGaining(masterId = 2L, exp = 20)

    world.tick(0.05f)

    verify(exactly = 1) { writeBehind.persist(world, listOf(first, second), withStatusEffects = false) }
  }

  @Test
  fun `gains that follow quickly are saved together`() {
    val master = world.masterGaining(masterId = 1L, exp = 10)
    world.tick(0.05f)

    repeat(20) {
      world.add(master, GainExp(10))
      world.tick(0.05f)
    }
    verify(exactly = 1) { writeBehind.persist(any(), any(), any()) }

    world.tick(5f)
    verify(exactly = 2) { writeBehind.persist(world, listOf(master), withStatusEffects = false) }
  }

  @Test
  fun `a level-up is saved at once`() {
    val master = world.masterGaining(masterId = 1L, exp = 10)
    world.tick(0.05f)

    world.add(master, GainExp(1_500))
    world.tick(0.05f)

    verify(exactly = 2) { writeBehind.persist(world, listOf(master), withStatusEffects = false) }
  }

  @Test
  fun `a tick without a gain writes nothing`() {
    world.tick(0.05f)

    verify(exactly = 0) { writeBehind.persist(any(), any(), any()) }
  }

  @Test
  fun `a gain on a creature that is not a master is not persisted`() {
    world.createEntity { id ->
      add(id, Exp(0, 1_000))
      add(id, Level(1))
      add(id, GainExp(10))
    }

    world.tick(0.05f)

    verify(exactly = 0) { writeBehind.persist(any(), any(), any()) }
  }

  /** What a party roster or a guild window shows has to follow a level-up, so the slices above are told. */
  @Test
  fun `a level-up is told once, with the master it belongs to`() {
    val master = world.masterGaining(masterId = 7L, exp = 2_500)
    world.add(master, Account(ACCOUNT))

    world.tick(0.05f)

    verify(exactly = 1) { levelUps.leveledUp(ACCOUNT, 7L, true) }
  }

  @Test
  fun `a level-up asks the recalc to refill health and mana, a smaller gain does not`() {
    val leveled = world.masterGaining(masterId = 7L, exp = 2_500)
    val short = world.masterGaining(masterId = 8L, exp = 10)

    world.tick(0.05f)

    assertTrue(world.has(leveled, RefillVitals::class))
    assertTrue(world.has(leveled, IsStatusValueDirty::class))
    assertFalse(world.has(short, RefillVitals::class))
  }

  @Test
  fun `a gain short of a level tells nobody`() {
    val master = world.masterGaining(masterId = 7L, exp = 10)
    world.add(master, Account(ACCOUNT))

    world.tick(0.05f)

    verify(exactly = 0) { levelUps.leveledUp(any(), any(), any()) }
  }

  @Test
  fun `an EXP gain bonus adds its percent to every gain`() {
    val master = world.masterGaining(masterId = 7L, exp = 200)
    world.add(master, CombatStats(CombatValues.OBJECT_BASELINE.copy(expGainPercent = 10)))

    world.tick(0.05f)

    assertEquals(220, world.get(master, Exp::class)!!.value)
  }

  private companion object {
    const val ACCOUNT = 42L
  }
}