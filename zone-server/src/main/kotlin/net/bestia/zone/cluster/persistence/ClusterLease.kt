package net.bestia.zone.cluster.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * Which node may do one cluster-wide job right now. Written by [ClusterLeaseRepository]'s statements only, so
 * [expiresAt] is always the database's clock and two hosts never compare their own.
 */
@Entity
@Table(name = "cluster_lease")
class ClusterLease(
  @Id
  @Column(length = NAME_LENGTH)
  val name: String,

  @Column(name = "node_id", nullable = false)
  val nodeId: Int,

  @Column(nullable = false)
  val incarnation: Long,

  /** Counts every change of holder, so a write can be told apart from one of an earlier holder. */
  @Column(nullable = false)
  val epoch: Long,

  @Column(name = "expires_at", nullable = false)
  val expiresAt: Instant,
) {
  companion object {
    const val NAME_LENGTH = 64
  }
}
