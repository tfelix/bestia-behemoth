package net.bestia.zone.economy

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.pop.PopulationSummary
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.world.persistence.PersistedWorld
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import net.bestia.zone.economy.persistence.SettlementLedger
import net.bestia.zone.economy.persistence.SettlementLedgerRepository

/**
 * When a settlement earns a database row, and when it loses one again.
 *
 * The first test is I18 and is the one the whole tier rests on: a world of three hundred towns is only
 * affordable because the ones nobody has done anything to are not written down. It is checked through
 * the *read* path on purpose, because that is the path where a row would be created by accident.
 */
class SettlementEconomyServiceTest {

  private val catalogue = EconomyCatalogue().apply { load() }
  private val sites = mockk<SettlementSiteIndex>()
  private val repository = mockk<SettlementLedgerRepository>(relaxed = true)
  private val worldService = mockk<WorldService>()
  private val clock = mockk<BestiaClock>()

  private var now = BestiaDateTime(year = 1, month = 2, day = 3, hour = 12, minute = 0, second = 0)

  private val service = SettlementEconomyService(
    catalogue = catalogue,
    step = EconomyStep(catalogue, UndamagedCapacity(), UnclaimedProduction()),
    damage = UndamagedCapacity(),
    sites = sites,
    money = PerResidentTreasury(),
    reserve = UnlimitedReserve(),
    treasuries = SettlementTreasuries(mockk(relaxed = true), worldService, mockk(relaxed = true)),
    repository = repository,
    // Runs the durable write on the calling thread, so a test can assert on it without waiting.
    asyncJobExecutor = mockk<AsyncJobExecutor>().also {
      every { it.submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
    },
    worldService = worldService,
    clock = clock,
  )

  init {
    every { sites.siteOf(VILLAGE) } returns site(population = 300)
    every { sites.siteOf(neq(VILLAGE)) } returns null
    every { worldService.record } returns mockk<PersistedWorld>().also {
      every { it.shapeVersion } returns SHAPE
      every { it.pipelineVersion } returns PIPELINE
    }
    every { clock.now() } answers { now }
    every { repository.findAll() } returns emptyList()
    // `save` is generic, and a relaxed mock answers a bare Object that cannot be cast back.
    every { repository.save(any()) } answers { firstArg() }
  }

  @Test
  fun `I18 - reading a town's prices never writes a row`() {
    val market = assertNotNull(service.marketOf(VILLAGE))

    assertTrue(market.priceOf("bread") > 0.0, "the read has to actually do something to prove anything")
    assertEquals(0, service.trackedSettlements, "an untouched settlement is being tracked")
    verify(exactly = 0) { repository.save(any()) }
  }

  @Test
  fun `and still does not, however long the town has stood there`() {
    service.marketOf(VILLAGE)
    now = now.copy(year = 3)

    service.marketOf(VILLAGE)

    verify(exactly = 0) { repository.save(any()) }
  }

  @Test
  fun `a settlement with no economy answers nothing rather than a free market`() {
    assertEquals(null, service.marketOf(VILLAGE + 1))
    assertEquals(null, service.referenceOf(VILLAGE + 1))
  }

  @Test
  fun `a disturbed town keeps a row, and drops it once it has come back`() {
    val reference = assertNotNull(service.referenceOf(VILLAGE))
    service.loadAll()

    // What a burnt-out village looks like on disk. Loading it is the only way in from here; a trade is
    // branch 12's job, and the point of this test is the *forgetting*.
    every { repository.findAll() } returns listOf(
      SettlementLedger.of(
        settlement = VILLAGE,
        state = LedgerState(
          deltaStock = reference.stock.mapValues { (_, standing) -> -standing },
          treasury = 0.0,
          lastStepDay = now.absoluteDay,
        ),
        shapeVersion = SHAPE,
        pipelineVersion = PIPELINE,
      )
    )
    service.loadAll()
    assertEquals(1, service.trackedSettlements, "the stored ledger was not picked up")

    // A month at a time, and a month is exactly the step ceiling - jumping the whole way in one go would
    // be clamped to thirty days and simulate the rest away, which is I15 working rather than the town
    // failing to recover.
    //
    // Far longer than I17's sixty days because the shelves are not the slow part: they refill inside
    // that, and it is the purse, emptied along with them, that needs about three of its two-month time
    // constants before the town is indistinguishable from one nothing ever happened to.
    repeat(9) {
      advanceOneMonth()
      service.catchUpAll()
      service.flush()
    }

    assertEquals(0, service.trackedSettlements, "the village recovered and its row was never deleted")
    verify { repository.deleteById(VILLAGE) }
  }

  @Test
  fun `looking at a disturbed town again on the same day writes nothing`() {
    service.settle(VILLAGE, "bread", units = 50, coins = 100, selling = false)
    service.flush()
    clearMocks(repository, answers = false)

    repeat(3) { service.marketOf(VILLAGE) }
    service.flush()

    verify(exactly = 0) { repository.save(any()) }
  }

  @Test
  fun `trades are written once per flush, not once per trade`() {
    service.settle(VILLAGE, "bread", units = 50, coins = 100, selling = false)
    service.settle(VILLAGE, "bread", units = 20, coins = 40, selling = false)

    verify(exactly = 0) { repository.save(any()) }

    service.flush()
    service.flush()

    verify(exactly = 1) { repository.save(any()) }
  }

  @Test
  fun `a trade moves the town's treasury by exactly the coins paid`() {
    val before = assertNotNull(service.marketOf(VILLAGE)).treasuryWith(0)

    service.settle(VILLAGE, "bread", units = 50, coins = 100, selling = false)
    service.settle(VILLAGE, "bread", units = 20, coins = 40, selling = true)

    assertEquals(before + 60.0, assertNotNull(service.marketOf(VILLAGE)).treasuryWith(0), 1e-9)
  }

  @Test
  fun `a donation grows the town's treasury by exactly the coins given`() {
    val before = assertNotNull(service.marketOf(VILLAGE)).treasuryWith(0)

    assertTrue(service.receive(VILLAGE, 1_000))

    assertEquals(before + 1_000.0, assertNotNull(service.marketOf(VILLAGE)).treasuryWith(0), 1e-9)
  }

  @Test
  fun `a place without books turns a donation away`() {
    assertFalse(service.receive(VILLAGE + 1, 1_000))
  }

  @Test
  fun `a town that holds more coin charges more`() {
    val before = assertNotNull(service.marketOf(VILLAGE))
    val treasury = before.treasuryWith(0)

    // Coin paid in for nothing, so only the purse moves and the stock price stays where it was.
    service.settle(VILLAGE, "bread", units = 0, coins = (treasury * 3).toLong(), selling = false)

    val after = assertNotNull(service.marketOf(VILLAGE))
    assertEquals(before.priceOf("bread") * 1.4, after.priceOf("bread"), 1e-9)
  }

  @Test
  fun `a town that lost its coin pays less but charges the same`() {
    val before = assertNotNull(service.marketOf(VILLAGE))
    val treasury = before.treasuryWith(0)

    // Coin paid out for nothing, so only the purse moves and the stock price stays where it was.
    service.settle(VILLAGE, "bread", units = 0, coins = (treasury * 0.5).toLong(), selling = true)

    val after = assertNotNull(service.marketOf(VILLAGE))
    assertEquals(before.priceOf("bread"), after.priceOf("bread"), 1e-9)
    assertEquals(before.payoutPriceOf("bread") * sqrt(0.5), after.payoutPriceOf("bread"), 1e-2)
  }

  @Test
  fun `a flush publishes how many towns are disturbed`() {
    service.settle(VILLAGE, "bread", units = 50, coins = 100, selling = false)

    assertEquals(0, service.disturbedSettlements, "the snapshot moved before the flush")

    service.flush()

    assertEquals(1, service.disturbedSettlements)
  }

  @Test
  fun `a town that recovers before its first flush is never written or deleted`() {
    service.settle(VILLAGE, "bread", units = 50, coins = 100, selling = false)

    repeat(9) {
      advanceOneMonth()
      service.catchUpAll()
    }
    service.flush()

    verify(exactly = 0) { repository.save(any()) }
    verify(exactly = 0) { repository.deleteById(any()) }
  }

  @Test
  fun `a row from another world is discarded rather than applied to whichever town has that index`() {
    val orphaned = SettlementLedger.of(VILLAGE, LedgerState(), shapeVersion = SHAPE + 1, pipelineVersion = PIPELINE)
    every { repository.findAll() } returns listOf(orphaned)

    val discarded = slot<List<SettlementLedger>>()
    every { repository.deleteAll(capture(discarded)) } returns Unit

    service.loadAll()

    assertEquals(0, service.trackedSettlements)
    assertEquals(listOf(orphaned), discarded.captured)
  }

  @Test
  fun `the books survive a round trip through the row`() {
    val state = LedgerState(
      deltaStock = mapOf("grain" to -42.5, "bread" to 3.25),
      deltaLogPrice = mapOf("grain" to 0.125),
      lastStepDay = 77.0,
    )

    val restored = SettlementLedger.of(VILLAGE, state, SHAPE, PIPELINE).toState()

    assertEquals(state, restored)
    assertFalse(restored.deltaLogPrice.containsKey("bread"), "a commodity nothing was stored for came back")
  }

  @Test
  fun `a node that gets a town from another node goes on from its copy and drops the row once the town is back`() {
    val reference = assertNotNull(service.referenceOf(VILLAGE))
    val ownTowns = mockk<OwnTowns> { every { isOwn(VILLAGE) } returns false }
    val takesOver = SettlementEconomyService(
      catalogue = catalogue,
      step = EconomyStep(catalogue, UndamagedCapacity(), UnclaimedProduction()),
      damage = UndamagedCapacity(),
      sites = sites,
      money = PerResidentTreasury(),
      reserve = UnlimitedReserve(),
      treasuries = SettlementTreasuries(mockk(relaxed = true), worldService, mockk(relaxed = true)),
      repository = repository,
      asyncJobExecutor = mockk<AsyncJobExecutor>().also {
        every { it.submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
      },
      worldService = worldService,
      clock = clock,
      ownTowns = ownTowns,
    )
    val burntOut = LedgerState(
      deltaStock = reference.stock.mapValues { (_, standing) -> -standing },
      treasury = 0.0,
      lastStepDay = now.absoluteDay,
    )

    takesOver.heard(SettlementEconomyService.News.Ledger(VILLAGE, burntOut))
    every { ownTowns.isOwn(VILLAGE) } returns true
    repeat(9) {
      advanceOneMonth()
      takesOver.catchUpAll()
      takesOver.flush()
    }

    assertEquals(0, takesOver.trackedSettlements)
    verify { repository.deleteById(VILLAGE) }
  }

  private fun advanceOneMonth() {
    now = if (now.month == BestiaDateTime.MONTHS_PER_YEAR) {
      now.copy(year = now.year + 1, month = 1)
    } else {
      now.copy(month = now.month + 1)
    }
  }

  private fun site(population: Int) = SettlementSite(
    index = VILLAGE,
    centre = Vec2d(0.0, 0.0),
    tier = SettlementTier.entries.first(),
    population = PopulationSummary(
      settlement = VILLAGE,
      position = Vec2d(0.0, 0.0),
      population = population,
      wealth = 0.4,
      householdCount = population / 4,
      seed = 1L,
      businesses = emptyList(),
      sectors = IntArray(7),
      traffic = 1.5,
    ),
    unordered = emptyList(),
  )

  private companion object {
    const val VILLAGE = 12
    const val SHAPE = 900L
    const val PIPELINE = 700L
  }
}
