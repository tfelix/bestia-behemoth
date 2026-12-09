package net.bestia.zone.economy.persistence

import net.bestia.zone.economy.ReserveStore
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface WorldTreasuryRepository : JpaRepository<WorldTreasury, Int> {

  /** Adds in the database, so two nodes that write at once both count. */
  @Modifying
  @Query(
    "update WorldTreasury t set t.reserve = t.reserve + :reserve, t.goldReleased = t.goldReleased + :goldReleased, " +
      "t.updatedAt = :now where t.id = ${WorldTreasury.SINGLETON}"
  )
  fun add(@Param("reserve") reserve: Double, @Param("goldReleased") goldReleased: Double, @Param("now") now: Instant): Int

  @Modifying
  @Query("update WorldTreasury t set t.balancedThroughDay = :day where t.id = ${WorldTreasury.SINGLETON}")
  fun markBalancedThrough(@Param("day") day: Double): Int

  @Query(
    "select new net.bestia.zone.economy.ReserveStore\$Totals(t.reserve, t.goldReleased) " +
      "from WorldTreasury t where t.id = ${WorldTreasury.SINGLETON}"
  )
  fun totals(): ReserveStore.Totals
}
