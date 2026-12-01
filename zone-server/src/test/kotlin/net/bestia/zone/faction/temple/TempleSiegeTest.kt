package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.DeedSite
import net.bestia.zone.faction.deed.DeedTallies
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.faction.warzone.WarZones
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TempleSiegeTest {

  private val world = testWorld()
  private val config = FactionConfig(
    temples = FactionConfig.Temples(hp = 30_000, defense = 60, hpPerLevel = 3_000, defensePerLevel = 10, stepCoinsPerLevel = 500),
  )
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val sites = mockk<TempleSites> {
    every { maxHpOf(any()) } answers { 30_000 + 3_000 * firstArg<Temple>().defense.level }
    every { defenseOf(any()) } answers { 60 + 10 * firstArg<Temple>().defense.level }
  }
  private val deeds = mockk<FactionDeeds>(relaxed = true)
  private val tallies = mockk<DeedTallies>(relaxed = true)
  private val warZones = mockk<WarZones>(relaxed = true)
  private val rumours = mockk<RumourService>(relaxed = true)
  private val coins = mockk<CoinPayments> { every { pay(any(), any(), any(), any(), any()) } returns true }
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any<Any>(), any()) } answers { secondArg<() -> Unit>().invoke() } }
  private val npcs = mockk<TempleNpcs>(relaxed = true)
  private val guards = mockk<TempleGuards>(relaxed = true)
  private val sut = TempleSiege(temples, sites, npcs, guards, mockk(relaxed = true), deeds, tallies, mockk(relaxed = true), warZones, rumours, coins, jobs, config)

  private val temple = Temple(40L, Faction.ETERNITY, 4, Vec3L(1, 2, 3), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)
  private val templeId = world.createEntity { id ->
    add(id, StandingTemple(40L))
    add(id, Health(current = 25_000, max = 30_000))
    add(id, CombatStats(CombatValues.ofStructure(60)))
  }

  init {
    temples.put(temple)
  }

  @Test
  fun `a member pays a step of fortification, and the fifth step adds a level of health and defense`() {
    val member = member(Faction.ETERNITY)

    repeat(5) { assertNull(sut.fortify(world, member, templeId)) }

    verify(exactly = 5) { coins.pay(world, member, 9L, 500, CoinSource.TEMPLE) }
    assertEquals(1, temples.of(40L)!!.defense.level)
    val health = world.get(templeId, Health::class)!!
    assertEquals(33_000 to 28_000, health.max to health.current, "the missing health stays missing")
    assertEquals(1_000L, sut.nextStepCoins(40L))
  }

  @Test
  fun `a rival cannot fortify it, nor can a member who cannot pay`() {
    assertEquals(OpError.FACTION_NOT_SWORN, sut.fortify(world, member(Faction.CHAOS), templeId))

    every { coins.pay(any(), any(), any(), any(), any()) } returns false
    assertEquals(OpError.TEMPLE_CANNOT_AFFORD_STEP, sut.fortify(world, member(Faction.ETERNITY), templeId))
  }

  @Test
  fun `a rival who razes it earns the deed, and its Order loses the temple's influence`() {
    val rival = member(Faction.CHAOS)

    sut.razed(world, 40L, rival)

    assertTrue(temples.all().isEmpty())
    verify { deeds.record(world, rival, FactionDeed.TEMPLE_RAZED, 4, DeedSite("temple:40", Vec3L(1, 2, 3))) }
    verify { tallies.dropTempleDeeds(Faction.ETERNITY, 4) }
    verify { rumours.post(RumourKind.TEMPLE_RAZED, 1, 2, any(), any()) }
    verify { npcs.dismiss(world, 40L) }
    verify { guards.dismiss(world, 40L) }
  }

  @Test
  fun `a temple its own member broke earns nobody a deed`() {
    sut.razed(world, 40L, member(Faction.ETERNITY))

    verify(exactly = 0) { deeds.record(any(), any(), any(), any(), any()) }
  }

  private fun member(faction: Faction): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = 9L, name = "Ash"))
      add(id, FactionMembership(faction))
    }
  }
}
