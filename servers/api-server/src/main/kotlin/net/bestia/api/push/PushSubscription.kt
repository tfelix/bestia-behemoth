package net.bestia.api.push

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.LocalDateTime

/** One browser or installed app that allowed notifications, with the keys its messages are encrypted to. */
@Entity
@Table(
  name = "push_subscription",
  indexes = [Index(name = "idx_push_subscription_account", columnList = "account_id")],
  uniqueConstraints = [UniqueConstraint(name = "uk_push_subscription_endpoint", columnNames = ["endpoint_hash"])],
)
class PushSubscription(
  @Column(name = "account_id", nullable = false)
  val accountId: Long,

  @Column(nullable = false, length = 1024)
  val endpoint: String,

  /** Carries the unique key, because [endpoint] is too long to index. */
  @Column(name = "endpoint_hash", nullable = false, length = 64, columnDefinition = "CHAR(64)")
  val endpointHash: String,

  /** The browser's public key and, in [auth], its secret (RFC 8291), base64url as the browser sends them. */
  @Column(nullable = false, length = 128)
  val p256dh: String,

  @Column(nullable = false, length = 64)
  val auth: String,

  @Column(name = "created_at", nullable = false)
  val createdAt: LocalDateTime = LocalDateTime.now(),
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0

  @Column(name = "last_ok_at", nullable = true)
  var lastOkAt: LocalDateTime? = null

  /** When the first of the failures since [lastOkAt] was. Null while the last message got through. */
  @Column(name = "failing_since", nullable = true)
  var failingSince: LocalDateTime? = null

  /** The last time it was known to work, for picking the one an account needs least. */
  val lastGoodAt: LocalDateTime
    get() {
      return lastOkAt ?: createdAt
    }
}
