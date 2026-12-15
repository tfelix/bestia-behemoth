package net.bestia.zone.socket

import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.util.AccountId
import java.util.concurrent.CompletableFuture

/** Runs connection events inline, so a test sees them in the order the inbox would run them. */
object InlineAccountTasks : AccountTaskExecutor {

  override fun onTick(accountId: AccountId, task: World.() -> Unit): CompletableFuture<Unit> {
    error("connection events run on IO")
  }

  override fun onIo(accountId: AccountId, task: () -> Unit): CompletableFuture<Unit> {
    return CompletableFuture.completedFuture(task())
  }
}
