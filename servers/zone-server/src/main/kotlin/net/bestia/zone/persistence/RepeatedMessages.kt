package net.bestia.zone.persistence

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.message.MessageAttempts
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

/** Handles a message again whose transaction lost a lock race. Two players trading can lock each other's rows. */
@Component
class RepeatedMessages(commits: CommitCounter) : MessageAttempts {
  private val repeatable = RepeatableWork(commits)

  override fun run(accountId: AccountId, work: () -> Unit) {
    val report = { e: Exception -> LOG.warn { "Work for account $accountId failed, trying again: ${e.message}" } }

    repeatable.run(onRetry = report, work = work)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
