package net.bestia.login.recovery

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.LocalDateTime

/** A recovery waiting out `account.recovery-wait`; see [PendingRecoveryService]. */
@Entity
@Table(
  name = "account_recovery",
  indexes = [
    Index(name = "idx_account_recovery_completes", columnList = "completes_at")
  ]
)
class AccountRecovery(
  @Id
  @Column(name = "account_id")
  val accountId: Long,

  /** The passkey made with the recovery code. It signs nobody in before [completesAt]. */
  @Column(name = "credential_id", nullable = false, unique = true)
  val credentialId: Long,

  @Column(name = "started_at", nullable = false)
  val startedAt: LocalDateTime,

  @Column(name = "completes_at", nullable = false)
  val completesAt: LocalDateTime
)
