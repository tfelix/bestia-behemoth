package net.bestia.login.gamelogin

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface LoginSessionRepository : JpaRepository<LoginSession, String> {

  @Modifying
  @Query("DELETE FROM LoginSession s WHERE s.expiresAt < :cutoff")
  fun deleteExpired(@Param("cutoff") cutoff: LocalDateTime): Int

  fun countByExpiresAtAfter(now: LocalDateTime): Long

  /** The sessions that passed their ceremony and could still hand out or redeem a code. */
  @Modifying
  @Query(
    "DELETE FROM LoginSession s WHERE s.accountId = :accountId AND s.status IN (" +
      "net.bestia.login.gamelogin.LoginSessionStatus.AUTHENTICATED, " +
      "net.bestia.login.gamelogin.LoginSessionStatus.CODE_ISSUED)"
  )
  fun deleteSignedInForAccount(@Param("accountId") accountId: Long): Int

  /** Binds a pending session to the account a ceremony authenticated; answers how many rows moved. */
  @Modifying
  @Query(
    "UPDATE LoginSession s SET s.status = net.bestia.login.gamelogin.LoginSessionStatus.AUTHENTICATED, " +
      "s.accountId = :accountId, s.credentialId = :credentialId, s.authenticatedAt = :now, " +
      "s.expiresAt = :expiresAt " +
      "WHERE s.idHash = :idHash AND s.status = net.bestia.login.gamelogin.LoginSessionStatus.PENDING " +
      "AND s.expiresAt > :now"
  )
  fun authenticate(
    @Param("idHash") idHash: String,
    @Param("accountId") accountId: Long,
    @Param("credentialId") credentialId: Long,
    @Param("now") now: LocalDateTime,
    @Param("expiresAt") expiresAt: LocalDateTime
  ): Int

  /** Moves a session one step forward, and only from [from]; answers how many rows moved. */
  @Modifying
  @Query(
    "UPDATE LoginSession s SET s.status = :to " +
      "WHERE s.idHash = :idHash AND s.status = :from AND s.expiresAt > :now"
  )
  fun advance(
    @Param("idHash") idHash: String,
    @Param("from") from: LoginSessionStatus,
    @Param("to") to: LoginSessionStatus,
    @Param("now") now: LocalDateTime
  ): Int

  /** Conditional, so two browsers opening the same link at once cannot both claim it. */
  @Modifying
  @Query(
    "UPDATE LoginSession s SET s.browserBindingHash = :bindingHash " +
      "WHERE s.idHash = :idHash AND s.browserBindingHash IS NULL " +
      "AND s.status = net.bestia.login.gamelogin.LoginSessionStatus.PENDING AND s.expiresAt > :now"
  )
  fun claimBrowser(
    @Param("idHash") idHash: String,
    @Param("bindingHash") bindingHash: String,
    @Param("now") now: LocalDateTime
  ): Int
}
