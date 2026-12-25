package net.bestia.zone.message

import net.bestia.zone.util.AccountId

/** Runs the work of a message off the tick, more than once where only bad luck made it fail. */
fun interface MessageAttempts {
  fun run(accountId: AccountId, work: () -> Unit)
}
