package net.bestia.zone.reliquary

import net.bestia.zone.item.container.ContainerOwners
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.reliquary.persistence.TownReliquaryRepository
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.treasure.persistence.RelicRecordRepository
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A town's temple box, against a real database. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class ReliquariesTest {

  @Autowired
  private lateinit var reliquaries: Reliquaries

  @Autowired
  private lateinit var boxes: TownReliquaryRepository

  @Autowired
  private lateinit var relicRecords: RelicRecordRepository

  @Autowired
  private lateinit var owners: ContainerOwners

  @Autowired
  private lateinit var inventory: InventoryService

  @Autowired
  private lateinit var items: ItemRepository

  @Autowired
  private lateinit var worldService: WorldService

  @Autowired
  private lateinit var testFixture: ScenarioDataSetup.TestFixture

  @Autowired
  private lateinit var transactionManager: PlatformTransactionManager

  private val tx: TransactionTemplate get() = TransactionTemplate(transactionManager)

  private fun carrier() = testFixture.itemTestMasterIds[1]

  @AfterEach
  fun cleanUp() {
    tx.executeWithoutResult {
      val owner = owners.lockedMaster(carrier())
      owner.container.takeInstance(COPY)
      owners.save(owner)
      boxes.deleteAll()
      relicRecords.deleteAll()
    }
  }

  @Test
  fun `a relic laid in the temple leaves the bag and lies in the town's box`() {
    tx.executeWithoutResult {
      val owner = owners.lockedMaster(carrier())
      inventory.grantInto(owner.container, items.findByIdentifierOrThrow("relic_blade").id, 1, freshId = COPY)
      owners.save(owner)
    }

    assertTrue(reliquaries.keep(carrier(), COPY, TOWN))

    tx.executeWithoutResult {
      assertTrue(boxes.findById(TOWN).orElseThrow().container.slots.any { it.uniqueId == COPY })
      assertFalse(owners.lockedMaster(carrier()).container.slots.any { it.uniqueId == COPY })
    }
    assertFalse(reliquaries.keep(carrier(), COPY, TOWN), "a relic the master no longer holds is not laid twice")
  }

  @Test
  fun `the artifacts the history kept are laid into their boxes once`() {
    val towns = worldService.generated.world.chronicle.settlements.indices.toSet()

    reliquaries.keepWhatTheHistoryKept(towns)
    val first = relicRecords.count()
    reliquaries.keepWhatTheHistoryKept(towns)

    assertEquals(first, relicRecords.count(), "a second boot lays nothing new")
    val kept = worldService.generated.world.chronicle.artifacts.count { it.holder < 0 && it.keptAt >= 0 }
    assertTrue(first <= kept, "only what the history kept is laid, $first of $kept")
  }

  private companion object {
    const val COPY = 9_400_001L
    const val TOWN = 9_001
  }
}
