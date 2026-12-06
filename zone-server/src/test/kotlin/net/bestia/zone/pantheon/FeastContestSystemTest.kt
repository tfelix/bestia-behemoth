package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Domain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.blessing.FortuneBlessing
import net.bestia.zone.pantheon.blessing.InsightBlessing
import net.bestia.zone.pantheon.blessing.ValorBlessing
import net.bestia.zone.pantheon.blessing.VigorBlessing
import net.bestia.zone.pantheon.blessing.WardBlessing
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.contract.ContributionLedger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeastContestSystemTest {

  private var today = 0L

  private val ledger = ContributionLedger()
  private val clock = mockk<BestiaClock> {
    every { now() } answers { dayOf(today) }
  }
  private val patrons = mockk<TownPatrons> {
    every { of(TOWN) } returns TownPatron(TOWN, 0, Domain.HUNT, null)
    every { godNameOf(any()) } returns "Orvath"
  }
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ValorBlessing(), VigorBlessing(), InsightBlessing(), FortuneBlessing(), WardBlessing())),
  )
  private val honor = mockk<HonorService>(relaxed = true)
  private val sites = mockk<SettlementSiteIndex> { every { siteOf(any()) } returns null }
  private val system = FeastContestSystem(ledger, clock, patrons, statusEffects, honor, sites, mockk(), mockk(relaxed = true))
  private val world = testWorld()
  private val key = TempleOfferings.contestKey(TOWN, FEAST_START)

  @Test
  fun `the contest stays open while the feast lasts`() {
    offer(master(1), 10.0)
    today = FEAST_START + BestiaDateTime.DAYS_PER_WEEK - 1

    system.update(world, 0f)

    assertEquals(1, ledger.sharesOf(key).size)
  }

  @Test
  fun `after the feast the three most generous are blessed for a week and honoured, the rest not`() {
    val masters = (1..4).map { master(it.toLong()) }
    masters.forEachIndexed { i, master -> offer(master, 10.0 * (i + 1)) }
    today = FEAST_START + BestiaDateTime.DAYS_PER_WEEK

    system.update(world, 0f)

    masters.drop(1).forEach { winner ->
      verify(exactly = 1) { honor.recordWith(any(), HonorAct.WIN_FEAST_CONTEST, winner, TOWN) }
      val blessing = blessingOf(winner)!!
      assertEquals(2, blessing.level)
    }
    verify(exactly = 0) { honor.recordWith(any(), any(), masters.first(), any()) }
    assertNull(blessingOf(masters.first()))
    assertTrue(ledger.sharesOf(key).isEmpty())
  }

  /** Noon of absolute Bestia [day]. */
  private fun dayOf(day: Long): BestiaDateTime {
    val bestiaSeconds = day * BestiaDateTime.HOURS_PER_DAY * 3_600 + 12 * 3_600

    return BestiaDateTime.since(java.time.Duration.ofSeconds((bestiaSeconds / BestiaDateTime.SPEED_FACTOR).toLong()))
  }

  private fun offer(master: EntityId, points: Double) {
    val info = world.get(master, Master::class)!!
    ledger.add(key, info.masterId, info.name, TempleOfferings.AXIS, points)
  }

  private fun master(masterId: Long): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = masterId, name = "Pilgrim $masterId"))
      add(id, StatusEffects())
    }
  }

  private fun blessingOf(master: EntityId): ActiveStatusEffect? {
    return world.get(master, StatusEffects::class)!!.activeEffects.firstOrNull { it.definitionId == StatusEffectId.VALOR_BLESSING.id }
  }

  private companion object {
    const val TOWN = 3
    const val FEAST_START = 600L
  }
}
