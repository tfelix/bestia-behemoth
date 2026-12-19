package net.bestia.zone.prose.persistence

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional
import org.springframework.data.jpa.repository.JpaRepository

interface TextJobBudgetRepository : JpaRepository<TextJobBudget, String> {

  /** Added in the database, so the time of several nodes that write at once adds up. */
  @Transactional
  @Modifying
  @Query("update TextJobBudget b set b.spentMillis = b.spentMillis + :millis where b.locale = :locale")
  fun spend(@Param("locale") locale: String, @Param("millis") millis: Long): Int
}
