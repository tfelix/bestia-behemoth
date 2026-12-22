package net.bestia.zone.townworks

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.PersistedWorld
import net.bestia.zone.world.settlement.SettlementFates
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TownWorkDonationsTest {

  private val world = mockk<World> {
    every { get(MASTER_ENTITY, Master::class) } returns Master(MASTER_ID, "Ada")
  }
  private val works = TownWorks(
    works = mockk(relaxed = true),
    donors = mockk(relaxed = true),
    worldService = mockk<WorldService> {
      every { record } returns mockk<PersistedWorld> {
        every { shapeVersion } returns 1
        every { pipelineVersion } returns 1
      }
    },
    asyncJobExecutor = mockk<AsyncJobExecutor>(relaxed = true),
    fates = SettlementFates.NONE,
  )
  private val catalogue = mockk<TownWorkCatalogue> {
    every { offeredIn(TOWN) } returns listOf(WORK)
    every { offeredIn(neq(TOWN)) } returns emptyList()
    every { goalOf(WORK) } returns GOAL
    every { playerTownNameOf(any()) } returns null
  }

  /** Every bag holds enough, and the database agrees at once. */
  private var bagHoldsEnough = true
  private val coins = mockk<CoinPayments> {
    every { payTo(world, MASTER_ENTITY, MASTER_ID, any(), CoinSource.DONATION, any()) } answers {
      if (bagHoldsEnough) arg<() -> Unit>(5).invoke()
      bagHoldsEnough
    }
  }
  private var townStands = true
  private val economy = mockk<SettlementEconomyService> {
    every { receive(TOWN, any()) } answers { townStands }
  }
  private val reserve = mockk<WorldReserve>(relaxed = true)
  private val honor = mockk<HonorService>(relaxed = true)

  private fun donations(terms: EconomyConfig.TownWorkTerms = EconomyConfig.TownWorkTerms()): TownWorkDonations {
    return TownWorkDonations(
      works, catalogue, coins, economy, reserve, honor, EconomyConfig(townWorks = terms),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
    )
  }

  @Test
  fun `a donation pays the town and counts toward the work`() {
    assertTrue(donations().donate(world, MASTER_ENTITY, TOWN, WORK, 10_000))

    verify { economy.receive(TOWN, 10_000) }
    assertEquals(10_000, works.donatedTo(TOWN, WORK))
    assertEquals(10_000, works.givenBy(TOWN, WORK, MASTER_ID))
  }

  @Test
  fun `a donation never takes more than the work still needs, and finishes it`() {
    assertTrue(donations().donate(world, MASTER_ENTITY, TOWN, WORK, GOAL + 9_999))

    verify { coins.payTo(world, MASTER_ENTITY, MASTER_ID, GOAL, CoinSource.DONATION, any()) }
    assertTrue(works.isBuilt(TOWN, WORK))
  }

  @Test
  fun `a built work takes no more coin`() {
    donations().donate(world, MASTER_ENTITY, TOWN, WORK, GOAL)

    assertFalse(donations().donate(world, MASTER_ENTITY, TOWN, WORK, 1_000))
    assertEquals(GOAL, works.donatedTo(TOWN, WORK))
  }

  @Test
  fun `a gift below the smallest donation is turned away`() {
    assertFalse(donations().donate(world, MASTER_ENTITY, TOWN, WORK, 99))

    verify(exactly = 0) { coins.payTo(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `the last coins a work needs may be fewer than the smallest donation`() {
    donations().donate(world, MASTER_ENTITY, TOWN, WORK, GOAL - 40)

    assertTrue(donations().donate(world, MASTER_ENTITY, TOWN, WORK, 40))
    assertTrue(works.isBuilt(TOWN, WORK))
  }

  @Test
  fun `a town that does not list the work takes nothing`() {
    assertFalse(donations().donate(world, MASTER_ENTITY, TOWN + 1, WORK, 1_000))
  }

  @Test
  fun `a short bag gives nothing and earns nothing`() {
    bagHoldsEnough = false

    assertFalse(donations().donate(world, MASTER_ENTITY, TOWN, WORK, 20_000))

    assertEquals(0, works.donatedTo(TOWN, WORK))
    verify(exactly = 0) { honor.recordWith(any(), any(), any(), any()) }
  }

  @Test
  fun `honor comes for every full share given to the work, across donations`() {
    repeat(3) { donations().donate(world, MASTER_ENTITY, TOWN, WORK, 6_000) }

    verify(exactly = 1) { honor.recordWith(world, HonorAct.DONATE_TO_TOWN, MASTER_ENTITY, TOWN) }
  }

  @Test
  fun `honor stops at the most one work pays`() {
    donations(EconomyConfig.TownWorkTerms(maxHonorPerWork = 2)).donate(world, MASTER_ENTITY, TOWN, WORK, 40_000)

    verify(exactly = 2) { honor.recordWith(world, HonorAct.DONATE_TO_TOWN, MASTER_ENTITY, TOWN) }
  }

  @Test
  fun `coin given to a town that fell before the database took it goes to the reserve`() {
    townStands = false

    donations().donate(world, MASTER_ENTITY, TOWN, WORK, 1_000)

    verify { reserve.charge(-1_000.0, CoinSource.DONATION) }
  }

  private companion object {
    const val TOWN = 7
    const val MASTER_ID = 3L
    const val MASTER_ENTITY = 99L
    const val GOAL = 50_000L
    val WORK = TownWork.POST_OFFICE_UPGRADE
  }
}
