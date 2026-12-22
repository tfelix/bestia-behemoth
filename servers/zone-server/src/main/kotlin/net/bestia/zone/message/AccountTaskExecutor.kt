package net.bestia.zone.message

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.AccountId
import java.util.concurrent.CompletableFuture

/** Runs one account's work strictly in order, on the tick thread or on an IO thread. See [AccountInbox]. */
interface AccountTaskExecutor {
  fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit>

  fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit>

  /** As [onIo], on threads of its own, for rare work that may take seconds. */
  fun onSlowIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return onIo(accountId, task)
  }

  /**
   * As [onSlowIo], for the account's session starting, ending or moving to another node. Never refused, however
   * much is waiting: a session that nobody ends locks the account out.
   */
  fun onSessionChange(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return onSlowIo(accountId, task)
  }
}
