package net.bestia.zone.economy.persistence

import net.bestia.zone.economy.ReserveStore
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

@Component
class JpaReserveStore(
  private val repository: WorldTreasuryRepository,
  private val transaction: TransactionTemplate,
) : ReserveStore {

  override fun find(): WorldTreasury? {
    return repository.findById(WorldTreasury.SINGLETON).orElse(null)
  }

  override fun deleteAll() {
    repository.deleteAll()
  }

  override fun overwrite(row: WorldTreasury) {
    repository.save(row)
  }

  override fun add(reserve: Double, goldReleased: Double, balancedThroughDay: Double?): ReserveStore.Totals {
    return transaction.execute {
      val rows = repository.add(reserve, goldReleased, Instant.now())
      check(rows == 1) { "The world reserve has no row to add to" }
      if (balancedThroughDay != null) repository.markBalancedThrough(balancedThroughDay)

      repository.totals()
    }!!
  }
}
