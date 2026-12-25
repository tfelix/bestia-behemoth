package net.bestia.login.recovery

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface RecoveryCodeRepository : JpaRepository<RecoveryCode, Long> {

  fun deleteAllByAccountId(accountId: Long)

  fun countByAccountIdAndUsedAtIsNull(accountId: Long): Long

  fun existsByAccountIdAndCodeHashAndUsedAtIsNull(accountId: Long, codeHash: String): Boolean

  /**
   * Conditional update for the same reason as the authorization code: two concurrent recoveries with one code must
   * not both succeed. [issuedBefore] leaves out a code that was issued after the recovery began.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
    """
    UPDATE RecoveryCode r
    SET r.usedAt = :now
    WHERE r.accountId = :accountId AND r.createdAt < :issuedBefore AND r.usedAt IS NULL
    """
  )
  fun spend(
    @Param("accountId") accountId: Long,
    @Param("issuedBefore") issuedBefore: LocalDateTime,
    @Param("now") now: LocalDateTime
  ): Int
}
