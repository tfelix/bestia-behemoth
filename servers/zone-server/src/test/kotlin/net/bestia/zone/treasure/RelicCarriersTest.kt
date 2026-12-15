package net.bestia.zone.treasure

import net.bestia.zone.item.container.ContainerOwners
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.persistence.findByIdentifierOrThrow
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.treasure.persistence.RelicRecord
import net.bestia.zone.treasure.persistence.RelicRecordRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Finds a relic's copy in a master's bag, against a real database. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class RelicCarriersTest {

  @Autowired
  private lateinit var carriers: RelicCarriers

  @Autowired
  private lateinit var records: RelicRecordRepository

  @Autowired
  private lateinit var owners: ContainerOwners

  @Autowired
  private lateinit var inventory: InventoryService

  @Autowired
  private lateinit var items: ItemRepository

  @Autowired
  private lateinit var testFixture: ScenarioDataSetup.TestFixture

  @Autowired
  private lateinit var transactionManager: PlatformTransactionManager

  private val tx: TransactionTemplate get() = TransactionTemplate(transactionManager)

  private fun holder() = testFixture.itemTestMasterIds[1]

  @AfterEach
  fun cleanUp() {
    tx.executeWithoutResult {
      val owner = owners.lockedMaster(holder())
      owner.container.takeInstance(COPY)
      owners.save(owner)
      records.deleteById(COPY)
    }
  }

  @Test
  fun `the master with the copy in their bag carries the relic`() {
    tx.executeWithoutResult {
      val owner = owners.lockedMaster(holder())
      inventory.grantInto(owner.container, items.findByIdentifierOrThrow("relic_blade").id, 1, freshId = COPY)
      owners.save(owner)
      records.save(RelicRecord(COPY, ARTIFACT))
    }

    val carrier = carriers.holderOf(ARTIFACT)

    assertEquals(holder(), carrier?.masterId)
    assertNull(carriers.holderOf(ARTIFACT + 1), "an artifact without a copy is carried by nobody")
  }

  private companion object {
    const val COPY = 9_300_001L
    const val ARTIFACT = 4_000
  }
}
