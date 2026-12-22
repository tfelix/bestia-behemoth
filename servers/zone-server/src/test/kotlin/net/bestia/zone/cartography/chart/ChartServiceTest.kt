package net.bestia.zone.cartography.chart

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.master.MasterDeletionService
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.cartography.coverage.CoverageCodec
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.LooseInstanceDisposal
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.world.MasterSpawnPointService
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.awt.Color
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.zone.cartography.persistence.MapChartRepository

/**
 * What a chart is worth: what surveying costs, what merging joins, and what a copy leaves behind.
 *
 * Against the real database rather than a mock container, because most of what could go wrong here is
 * relational - a chart row keyed by an item instance, a blank consumed inside the same transaction that mints
 * the chart, and a merge that has to delete a row before the row it points at.
 *
 * Every test creates its own master. The class is not `@Transactional` (see [MasterFactory.create], which runs
 * `REQUIRES_NEW`), so a shared one would carry the previous test's charts.
 */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class ChartServiceTest {

  @Autowired
  private lateinit var chartService: ChartService

  @Autowired
  private lateinit var chartedGround: ChartedGround

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var masterFactory: MasterFactory

  @Autowired
  private lateinit var masterSpawnPointService: MasterSpawnPointService

  @Autowired
  private lateinit var mapChartRepository: MapChartRepository

  @Autowired
  private lateinit var worldService: WorldService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var itemRepository: ItemRepository

  @Autowired
  private lateinit var masterDeletionService: MasterDeletionService

  @Autowired
  private lateinit var looseInstanceDisposal: LooseInstanceDisposal

  @Autowired
  private lateinit var itemInstanceRepository: ItemInstanceRepository

  @Autowired
  private lateinit var transactionManager: PlatformTransactionManager

  private val created = mutableListOf<Master>()

  /**
   * Deletes the masters this class made.
   *
   * Not tidiness - an account has a hard cap on how many masters it may hold, so without this every test after
   * the first fails with [net.bestia.zone.master.MaxMastersReachedException]. It also puts the chart
   * foreign key through its cleanup path on every single test.
   */
  @AfterEach
  fun deleteCreatedMasters() {
    created.forEach { masterDeletionService.delete(ACCOUNT_ID, it.id, it.name) }
    created.clear()
  }

  @Test
  fun `a new master already holds a chart of the ground it woke up on`() {
    // Charts are the only source of map knowledge, so this is what stops a fresh master's map being blank.
    val master = givenMaster()
    val home = homePosition(master)

    val coverage = chartService.inventoryCoverage(master.id)

    assertFalse(coverage.isEmpty, "a new master has nothing charted at all")
    assertTrue(coverage.contains(home.first, home.second), "the starter chart does not cover the spawn point")
  }

  @Test
  fun `a finished survey produces a chart of the surveyed ground and takes no paper`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 2)

    val result = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 40_000.0, 40_000.0, 1_000.0))

    assertNotNull(mapChartRepository.findByItemInstanceId(result.uniqueId), "no chart row for the new instance")
    assertTrue(result.cells > 700, "a 1 km survey should be about 767 cells, was ${result.cells}")

    val coverage = chartService.inventoryCoverage(master.id)
    assertTrue(coverage.contains(40_000.0, 40_000.0))

    // The cast paid for the paper, so the chart takes none.
    assertEquals(2, blanksHeld(master.id))
  }

  @Test
  fun `merging joins both surveys into a new chart and consumes both`() {
    val master = givenMaster()

    val west = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))
    val east = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 60_000.0, 60_000.0, 1_000.0))

    val merged = assertIs<ChartService.Result.Ok>(chartService.merge(master.id, west.uniqueId, east.uniqueId))

    assertFalse(merged.uniqueId == west.uniqueId || merged.uniqueId == east.uniqueId, "a merge makes a new chart")
    assertEquals(west.cells + east.cells, merged.cells, "the two discs do not overlap, so the counts add")

    val made = assertNotNull(mapChartRepository.findByItemInstanceId(merged.uniqueId))
    val coverage = CoverageCodec.decode(made.coverage, chartService.grid)
    assertTrue(coverage.contains(30_000.0, 30_000.0))
    assertTrue(coverage.contains(60_000.0, 60_000.0))

    // Both inputs are gone from the inventory *and* from the chart table.
    for (consumed in listOf(west, east)) {
      assertNull(inventoryService.heldInstance(master.id, consumed.uniqueId))
      assertNull(mapChartRepository.findByItemInstanceId(consumed.uniqueId))
    }
  }

  /** `map_chart.item_instance_id` is a foreign key, so the chart row has to go first. */
  @Test
  fun `a chart destroyed on the ground takes its chart row with it`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 1)
    val chart = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))
    val chartItemId = requireNotNull(itemRepository.findByIdentifier(ChartService.CHART_IDENTIFIER)).id
    assertNotNull(inventoryService.removeOneFromMaster(master.id, chartItemId, 1, chart.uniqueId))

    looseInstanceDisposal.destroy(chart.uniqueId)

    assertNull(mapChartRepository.findByItemInstanceId(chart.uniqueId))
    assertFalse(itemInstanceRepository.existsById(chart.uniqueId))
  }

  @Test
  fun `a chart cannot be merged into itself`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 1)
    val chart = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))

    val result = chartService.merge(master.id, chart.uniqueId, chart.uniqueId)

    assertEquals(OpError.CHART_MERGE_SAME, assertIs<ChartService.Result.Refused>(result).error)
    assertNotNull(mapChartRepository.findByItemInstanceId(chart.uniqueId), "the refusal ate the chart")
  }

  @Test
  fun `merging something that is not a held chart is refused`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 1)
    val chart = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))

    val result = chartService.merge(master.id, chart.uniqueId, secondUniqueId = 999_999L)

    assertEquals(OpError.CHART_NOT_FOUND, assertIs<ChartService.Result.Refused>(result).error)
  }

  @Test
  fun `copying leaves the original, produces the same coverage and takes no paper itself`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 1)
    val original = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))

    val copy = assertIs<ChartService.Result.Ok>(chartService.copy(master.id, original.uniqueId))

    assertFalse(copy.uniqueId == original.uniqueId, "a copy has to be its own item")
    assertEquals(original.cells, copy.cells)
    assertNotNull(mapChartRepository.findByItemInstanceId(original.uniqueId), "copying consumed the original")
    // The cast or the web client command pays the paper and ink.
    assertEquals(1, blanksHeld(master.id))
  }

  @Test
  fun `coverage is the union of every chart held`() {
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 2)
    chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0)
    chartService.mint(master.id, 60_000.0, 60_000.0, 1_000.0)

    val coverage = chartService.inventoryCoverage(master.id)

    assertTrue(coverage.contains(30_000.0, 30_000.0))
    assertTrue(coverage.contains(60_000.0, 60_000.0))
    assertFalse(coverage.contains(45_000.0, 45_000.0), "the gap between two charts must stay under fog")
  }

  @Test
  fun `a chart surveyed in a world that has been regenerated is ignored, not shown`() {
    // The coordinates are the same numbers over different terrain, so showing it would put its owner somewhere
    // they have never been. The row is kept - only reading it is refused.
    val master = givenMaster()
    inventoryService.addItem(master.id, ChartService.BLANK_IDENTIFIER, 1)
    val chart = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 30_000.0, 30_000.0, 1_000.0))

    val row = assertNotNull(mapChartRepository.findByItemInstanceId(chart.uniqueId))
    row.worldShapeVersion = worldService.record.shapeVersion + 1
    mapChartRepository.save(row)

    assertFalse(chartService.inventoryCoverage(master.id).contains(30_000.0, 30_000.0))
    assertNotNull(mapChartRepository.findByItemInstanceId(chart.uniqueId), "the stale chart was thrown away")
  }

  @Test
  fun `the map follows a chart out of the bag and back into it at once`() {
    val master = givenMaster()
    val chart = assertIs<ChartService.Result.Ok>(chartService.mint(master.id, 40_000.0, 40_000.0, 1_000.0))
    assertTrue(chartedGround.of(master.id).contains(40_000.0, 40_000.0))

    inventoryService.removeOneFromOwner(master.id, null, chart.item.id, 1, chart.uniqueId)
    assertFalse(chartedGround.of(master.id).contains(40_000.0, 40_000.0), "a chart given away still shows its ground")

    inventoryService.grantToOwner(master.id, null, chart.item.id, 1, chart.uniqueId)
    assertTrue(chartedGround.of(master.id).contains(40_000.0, 40_000.0), "a chart received shows nothing")
  }

  /** Blanks in the master's bag, read off the container so a spent stack simply reports zero. */
  private fun blanksHeld(masterId: Long): Int {
    val blankId = requireNotNull(itemRepository.findByIdentifier(ChartService.BLANK_IDENTIFIER)) {
      "items.yml has no '${ChartService.BLANK_IDENTIFIER}'"
    }.id

    // Inside a transaction: the container's slots are a lazy collection, and this test class is deliberately
    // not @Transactional (see the class note), so reading them bare throws LazyInitializationException.
    return TransactionTemplate(transactionManager).execute {
      masterRepository.findByIdOrThrow(masterId).container.slots
        .filter { it.template.id == blankId }
        .sumOf { it.amount }
    }!!
  }

  private fun homePosition(master: Master): Pair<Double, Double> {
    val voxelSize = worldService.config.voxelSize
    return master.spawnPosition.x * voxelSize to master.spawnPosition.y * voxelSize
  }

  private fun givenMaster(): Master = createMaster().also { created += it }

  private fun createMaster(): Master = masterFactory.create(
    ACCOUNT_ID,
    MasterFactory.CreateMasterData(
      name = "surveyor${NEXT_NAME.getAndIncrement()}",
      hairColor = Color.BLUE,
      skinColor = Color.BLUE,
      hair = Hairstyle.HAIR_1,
      face = Face.FACE_1,
      body = BodyType.BODY_M_1,
      spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
      slot = FREE_SLOT
    )
  )

  private companion object {
    /** Account 3 of the fixture: it starts with a single master, so there are free slots to create into. */
    const val ACCOUNT_ID = 3L

    /** The fixture's own master holds slot 0, and each test deletes the one it makes. */
    const val FREE_SLOT = 1
    val NEXT_NAME = AtomicInteger(1)
  }
}
