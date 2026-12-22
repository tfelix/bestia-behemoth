package net.bestia.zone.message

import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The background jobs each account's messages left behind and that have not run yet, such as database writes.
 * [AccountInbox] starts no further message of an account that has [LIMIT] of them, so a client cannot queue work
 * faster than it gets done.
 */
@Component
class AccountBacklog {

  private class Entry {
    var outstanding = 0
    var resume: (() -> Unit)? = null
  }

  private val entries = ConcurrentHashMap<AccountId, Entry>()
  private val worksFor = ThreadLocal<AccountId?>()

  /** Runs [work]; the jobs it queues on this thread count for [accountId]. */
  fun attributeTo(accountId: AccountId, work: () -> Unit) {
    worksFor.set(accountId)
    try {
      work()
    } finally {
      worksFor.remove()
    }
  }

  /** @return the account a job queued now counts for, which [jobDone] must be told, or null for the server's own work */
  fun jobQueued(): AccountId? {
    val accountId = worksFor.get() ?: return null
    entries.compute(accountId) { _, existing -> (existing ?: Entry()).also { it.outstanding++ } }

    return accountId
  }

  fun jobDone(accountId: AccountId) {
    var resume: (() -> Unit)? = null

    entries.computeIfPresent(accountId) { _, entry ->
      entry.outstanding--
      if (entry.outstanding < LIMIT) {
        resume = entry.resume
        entry.resume = null
      }
      if (entry.outstanding == 0) null else entry
    }

    resume?.invoke()
  }

  /** Runs [start] now, or on the thread that finishes the job which brings the account below [LIMIT] again. */
  fun whenRoom(accountId: AccountId, start: () -> Unit) {
    var hasRoom = true

    entries.computeIfPresent(accountId) { _, entry ->
      if (entry.outstanding >= LIMIT) {
        check(entry.resume == null) { "Account $accountId waits for room already" }
        entry.resume = start
        hasRoom = false
      }
      entry
    }

    if (hasRoom) start()
  }

  companion object {
    /** Far more than a player's clicks leave behind, far less than would delay everybody else's writes. */
    const val LIMIT = 64
  }
}
