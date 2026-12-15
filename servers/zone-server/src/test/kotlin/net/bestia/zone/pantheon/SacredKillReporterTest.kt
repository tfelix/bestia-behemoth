package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Domain
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorFixture
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals

class SacredKillReporterTest {

  private val patrons = mockk<TownPatrons>().also {
    every { it.of(any()) } returns null
    every { it.of(HonorFixture.VILLAGE) } returns TownPatron(HonorFixture.VILLAGE, 0, Domain.HUNT, SACRED)
  }
  private val fixture = HonorFixture { f ->
    listOf(SacredKillReporter(f.service, f.masters, patrons, f.sites, f.worldService))
  }
  private val world = fixture.world

  @Test
  fun `killing the sacred species near a town costs honor there`() {
    fixture.settlementAt = { HonorFixture.VILLAGE }
    val killer = fixture.master(HERE)
    val before = world.get(killer, Honor::class)!!.shownValue

    kill(killer, wild(SACRED))

    assertEquals(before - 2, world.get(killer, Honor::class)!!.shownValue)
    assertEquals(fixture.rules.settlement.start - 25, fixture.service.settlementValue(fixture.masterIdOf(killer), HonorFixture.VILLAGE))
  }

  @Test
  fun `another species costs nothing`() {
    fixture.settlementAt = { HonorFixture.VILLAGE }
    val killer = fixture.master(HERE)
    val before = world.get(killer, Honor::class)!!.shownValue

    kill(killer, wild(OTHER))

    assertEquals(before, world.get(killer, Honor::class)!!.shownValue)
  }

  @Test
  fun `the sacred species far from any town costs nothing`() {
    val killer = fixture.master(HERE)
    val before = world.get(killer, Honor::class)!!.shownValue

    kill(killer, wild(SACRED))

    assertEquals(before, world.get(killer, Honor::class)!!.shownValue)
  }

  @Test
  fun `an owned bestia of the species is not the town's to mourn`() {
    fixture.settlementAt = { HonorFixture.VILLAGE }
    val killer = fixture.master(HERE)
    val before = world.get(killer, Honor::class)!!.shownValue
    val owned = wild(SACRED).also { world.add(it, Account(accountId = 99)) }

    kill(killer, owned)

    assertEquals(before, world.get(killer, Honor::class)!!.shownValue)
  }

  private fun wild(species: Long): EntityId {
    return world.createEntity { id ->
      add(id, EntityVisual(VisualKind.BESTIA, species))
      add(id, Position.fromVec3(HERE))
    }
  }

  private fun kill(by: EntityId, victim: EntityId) {
    world.add(victim, TakenDamage().also { it.addDamage(by, 20) })
    world.add(victim, Dead())
    world.tick(0.1f)
  }

  private companion object {
    val HERE = Vec3L(10_000, 10_000, 0)
    const val SACRED = 7L
    const val OTHER = 8L
  }
}
