package net.bestia.zone.cluster.persistence

import net.bestia.zone.cluster.LeaseStore
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

@Component
class JpaLeaseStore(
  private val repository: ClusterLeaseRepository,
  private val transaction: TransactionTemplate,
) : LeaseStore {

  override fun renewOrTake(name: String, nodeId: Int, incarnation: Long, length: Duration): Long? {
    val held = transaction.execute {
      if (repository.renewOrTake(name, nodeId, incarnation, length.seconds) == 1) repository.epochOf(name) else null
    }
    if (held != null) return held

    return insertHeld(name, nodeId, incarnation, length)
  }

  /** A lease nobody ever held has no row yet. Null when it has one after all: another node holds it. */
  private fun insertHeld(name: String, nodeId: Int, incarnation: Long, length: Duration): Long? {
    return try {
      transaction.execute {
        if (repository.existsById(name)) return@execute null
        repository.insertHeld(name, nodeId, incarnation, length.seconds)
        FIRST_EPOCH
      }
    } catch (_: DataIntegrityViolationException) {
      null
    }
  }

  override fun giveUp(name: String, nodeId: Int, incarnation: Long) {
    transaction.execute { repository.giveUp(name, nodeId, incarnation) }
  }

  private companion object {
    const val FIRST_EPOCH = 1L
  }
}
