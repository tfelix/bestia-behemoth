package net.bestia.zone.persistence

import org.springframework.stereotype.Component
import org.springframework.transaction.TransactionExecution
import org.springframework.transaction.TransactionExecutionListener

/** Counts what each thread committed. Spring Boot hands every such listener to the transaction manager. */
@Component
class CommitCounter : TransactionExecutionListener {
  private val commits = ThreadLocal.withInitial { 0L }

  fun ofThisThread(): Long {
    return commits.get()
  }

  /** A commit that failed counts too: the connection may have broken after the database took it. */
  override fun afterCommit(transaction: TransactionExecution, commitFailure: Throwable?) {
    if (!transaction.isReadOnly) {
      commits.set(commits.get() + 1)
    }
  }
}
