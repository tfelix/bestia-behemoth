package net.bestia.zone.cluster.persistence

import net.bestia.zone.cluster.ClusterNodeStore
import net.bestia.zone.cluster.ClusterNodeStore.NodeRow
import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import net.bestia.zone.cluster.NodeCard
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

/**
 * Each call is its own transaction: a claim sleeps between two of them and must hold no lock meanwhile. The heartbeat
 * has a connection of its own, see [HeartbeatConnection].
 */
@Component
class JpaClusterNodeStore(
  private val repository: ClusterNodeRepository,
  private val transaction: TransactionTemplate,
  private val heartbeats: HeartbeatConnection,
) : ClusterNodeStore {

  override fun find(nodeId: Int): NodeRow? {
    return transaction.execute {
      repository.findById(nodeId).map { NodeRow(it.nodeId, it.incarnation, it.beat, it.stopped) }.orElse(null)
    }
  }

  override fun insert(nodeId: Int, endpoints: NodeCard): Boolean {
    return try {
      transaction.execute {
        if (repository.existsById(nodeId)) return@execute false
        repository.saveAndFlush(
          ClusterNode(nodeId, incarnation = 1, beat = 0, stopped = false, endpoints.public, endpoints.link, endpoints.simulatesWorld)
        )
        true
      } ?: false
    } catch (_: DataIntegrityViolationException) {
      // Two nodes with one id started in the same moment and the other one's row went in first.
      false
    }
  }

  override fun takeOver(seen: NodeRow, endpoints: NodeCard): Boolean {
    val changed = transaction.execute {
      repository.takeOver(
        seen.nodeId, seen.incarnation, seen.beat, seen.stopped, endpoints.public, endpoints.link, endpoints.simulatesWorld,
        Instant.now()
      )
    }
    return changed == 1
  }

  override fun beat(nodeId: Int, incarnation: Long): Boolean {
    return heartbeats.beat(nodeId, incarnation, Instant.now())
  }

  override fun markStopped(nodeId: Int, incarnation: Long) {
    transaction.execute { repository.markStopped(nodeId, incarnation) }
  }

  override fun running(): List<RunningNode> {
    return transaction.execute {
      repository.findByStoppedFalse().map { RunningNode(it.nodeId, it.incarnation, it.linkEndpoint, it.simulatesWorld, it.publicEndpoint) }
    } ?: emptyList()
  }
}
