package net.bestia.zone.worldboss.agenda

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.prop.SettlementFateService
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.settlement.StandingSettlements
import net.bestia.zone.world.settlement.StartTownMarkets
import net.bestia.zone.worldboss.WorldBossConfig
import net.bestia.zone.worldboss.WorldBossState
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BossRaidsTest {

  private val down = HashSet<Long>()
  private val fallen = HashSet<Int>()
  private val sanctuaries = HashSet<Double>()
  private val startTownsHere = HashSet<Int>()

  private val houses = mapOf(NEAR to listOf(house(11, 1_000.0), house(12, 1_050.0)), FAR to listOf(house(21, 5_000.0)))
  private val sites = mockk<SettlementSiteIndex> {
    every { entries() } returns listOf(entry(NEAR, 1_000.0), entry(FAR, 5_000.0), entry(OUT_OF_REACH, 30_000.0))
    every { doorstepOf(any()) } answers { firstArg<SettlementSite.Building>().door.let { Vec3L(it.x.toLong(), 0, 0) } }
  }
  private val fates = mockk<SettlementFateService>(relaxed = true) {
    every { hasFallen(any()) } answers { firstArg() in fallen }
    every { housesOf(any()) } answers { houses[firstArg<Int>()].orEmpty() }
    every { isStanding(any()) } answers { firstArg() !in down }
  }
  private val startTowns = mockk<StartTownMarkets> { every { isStartTown(any()) } answers { firstArg() in startTownsHere } }
  private val provinces = mockk<ProvinceService> { every { isSanctuaryAt(any(), any()) } answers { firstArg() in sanctuaries } }
  private val worldService = mockk<WorldService> {
    every { config } returns WorldConfig(seed = 1L, widthCells = 128, heightCells = 128)
  }
  private val now = Instant.parse("2026-12-22T10:00:00Z")
  private val world = testWorld()
  private val sut = BossRaids(
    sites, fates, startTowns, provinces, worldService, WorldBossConfig(), world, Clock.fixed(now, ZoneOffset.UTC),
  )

  private fun entry(index: Int, x: Double): StandingSettlements.Entry {
    return mockk {
      every { this@mockk.index } returns index
      every { this@mockk.x } returns x
      every { y } returns 0.0
    }
  }

  private fun house(propId: Long, x: Double): SettlementSite.Building {
    return SettlementSite.Building(propId, BuildingFunction.RESIDENCE, Vec2d(x, 0.0), Vec2d(x, 0.0), 0.0, -1)
  }

  @Test
  fun `it marches on the nearest town and begins with the nearest house`() {
    assertEquals(BossRaids.Target(NEAR, 11, Point(1_000, 0)), sut.firstTarget(Point(0, 0)))
  }

  @Test
  fun `start towns, sanctuaries and fallen towns are spared`() {
    startTownsHere += NEAR
    assertEquals(FAR, sut.firstTarget(Point(0, 0))?.settlement)

    startTownsHere.clear()
    sanctuaries += 1_000.0
    assertEquals(FAR, sut.firstTarget(Point(0, 0))?.settlement)

    fallen += FAR
    assertNull(sut.firstTarget(Point(0, 0)), "the third is out of reach")
  }

  @Test
  fun `it goes on to the next house, also when this node does not know that the last is down`() {
    val next = sut.nextTarget(WorldBossState.Raid(NEAR, listOf(11)), Point(1_000, 0))
    assertEquals(12, next?.building)

    down += 12
    assertNull(sut.nextTarget(WorldBossState.Raid(NEAR, listOf(11)), Point(1_000, 0)))
  }

  @Test
  fun `a wrecked house is built up again after three days`() {
    sut.wreck(world, WorldBossState.Raid(NEAR, listOf(11, 12)))

    verify(exactly = 1) { fates.wreck(world, NEAR, 12, Instant.parse("2026-12-25T10:00:00Z")) }
  }

  private companion object {
    const val NEAR = 1
    const val FAR = 2
    const val OUT_OF_REACH = 3
  }
}
