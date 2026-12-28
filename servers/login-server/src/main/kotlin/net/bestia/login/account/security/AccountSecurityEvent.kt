package net.bestia.login.account.security

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import net.bestia.login.gamelogin.LoginClient
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime

@Entity
@Table(
  name = "account_security_event",
  indexes = [
    Index(name = "idx_account_security_event_account", columnList = "account_id, created_at"),
    Index(name = "idx_account_security_event_created", columnList = "created_at")
  ]
)
class AccountSecurityEvent(
  @Column(name = "account_id", nullable = false)
  val accountId: Long,

  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Enumerated(EnumType.STRING)
  @Column(name = "event_type", nullable = false, length = 32)
  val type: SecurityEventType,

  /** The passkey the event is about, or the one that caused it; it may have been removed since. */
  @Column(name = "credential_id", nullable = true)
  val credentialId: Long? = null,

  @JdbcTypeCode(SqlTypes.VARCHAR)
  @Enumerated(EnumType.STRING)
  @Column(nullable = true, length = 16)
  val client: LoginClient? = null,

  @Column(name = "created_at", nullable = false)
  val createdAt: LocalDateTime = LocalDateTime.now()
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0
}
