package net.bestia.zone.cluster.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** One zone node. See [net.bestia.zone.cluster.ClusterNodeStore.NodeRow] for what the counters mean. */
@Entity
@Table(name = "cluster_node")
class ClusterNode(
  @Id
  @Column(name = "node_id")
  val nodeId: Int,

  @Column(nullable = false)
  var incarnation: Long,

  @Column(nullable = false)
  var beat: Long,

  @Column(nullable = false)
  var stopped: Boolean,

  @Column(name = "public_endpoint", nullable = false, length = ENDPOINT_LENGTH)
  var publicEndpoint: String,

  /** Where other nodes reach this one. Null until nodes talk to each other. */
  @Column(name = "link_endpoint", length = ENDPOINT_LENGTH)
  var linkEndpoint: String? = null,

  /** The node's own clock at its last heartbeat, for people and dashboards. No rule reads it. */
  @Column(name = "heartbeat_at", nullable = false)
  var heartbeatAt: Instant = Instant.now(),
) {
  companion object {
    const val ENDPOINT_LENGTH = 255
  }
}
