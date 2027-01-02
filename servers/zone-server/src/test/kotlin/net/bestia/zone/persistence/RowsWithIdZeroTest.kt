package net.bestia.zone.persistence

import jakarta.persistence.EntityManager
import net.bestia.zone.economy.persistence.SettlementLedger
import net.bestia.zone.economy.persistence.SettlementLedgerRepository
import net.bestia.zone.economy.persistence.SettlementTreasury
import net.bestia.zone.economy.persistence.SettlementTreasuryRepository
import net.bestia.zone.reliquary.persistence.TownReliquary
import net.bestia.zone.reliquary.persistence.TownReliquaryRepository
import net.bestia.zone.stronghold.persistence.EmpyriteSeedState
import net.bestia.zone.stronghold.persistence.EmpyriteSeedStateRepository
import net.bestia.zone.worldevent.persistence.EventProvince
import net.bestia.zone.worldevent.persistence.EventProvinceRepository
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals

/**
 * Spring Data takes a primitive id of 0 for a row that was never saved: it skips the delete and inserts on every save.
 * Rolled back, because the rows belong to the world the tests of this JVM share.
 */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
@Transactional
class RowsWithIdZeroTest {

  @Autowired
  private lateinit var provinces: EventProvinceRepository

  @Autowired
  private lateinit var seeds: EmpyriteSeedStateRepository

  @Autowired
  private lateinit var ledgers: SettlementLedgerRepository

  @Autowired
  private lateinit var treasuries: SettlementTreasuryRepository

  @Autowired
  private lateinit var reliquaries: TownReliquaryRepository

  @Autowired
  private lateinit var entities: EntityManager

  @Test
  fun `the first province's row of an older split is replaced`() {
    replaces(provinces, { version -> EventProvince(provinceIndex = 0, partitionVersion = version) }, EventProvince::partitionVersion)
  }

  @Test
  fun `the best seed's row of an older world is replaced`() {
    replaces(seeds, { version -> EmpyriteSeedState(rank = 0, pipelineVersion = version) }, EmpyriteSeedState::pipelineVersion)
  }

  @Test
  fun `the first town's ledger is saved again and replaced`() {
    val row = { version: Long -> SettlementLedger(settlement = 0, pipelineVersion = version) }

    savesAgain(ledgers, row, SettlementLedger::pipelineVersion)
    replaces(ledgers, row, SettlementLedger::pipelineVersion)
  }

  @Test
  fun `the first town's treasury is saved again and replaced`() {
    val row = { version: Long -> SettlementTreasury(settlement = 0, pipelineVersion = version) }

    savesAgain(treasuries, row, SettlementTreasury::pipelineVersion)
    replaces(treasuries, row, SettlementTreasury::pipelineVersion)
  }

  @Test
  fun `the first town's reliquary goes with its world`() {
    reliquaries.deleteAll()
    reliquaries.save(TownReliquary(settlement = 0))
    forget()

    reliquaries.deleteAll()
    forget()

    assertEquals(0, reliquaries.count())
  }

  /** As the write-behind does it: a fresh object each time, without reading the row first. */
  private fun <T : Any> savesAgain(repository: JpaRepository<T, Int>, row: (Long) -> T, versionOf: (T) -> Long) {
    repository.deleteAllInBatch()
    forget()
    for (version in 1L..2L) {
      repository.save(row(version))
      forget()
    }

    assertEquals(listOf(2L), repository.findAll().map(versionOf))
  }

  private fun <T : Any> replaces(repository: JpaRepository<T, Int>, row: (Long) -> T, versionOf: (T) -> Long) {
    repository.deleteAllInBatch()
    forget()
    repository.save(row(1))
    forget()

    repository.deleteAll(repository.findAll())
    repository.save(row(2))
    forget()

    assertEquals(listOf(2L), repository.findAll().map(versionOf))
  }

  private fun forget() {
    entities.flush()
    entities.clear()
  }
}
