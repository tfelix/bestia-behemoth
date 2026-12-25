package net.bestia.zone.util

import java.util.concurrent.ConcurrentHashMap

/**
 * What each account may do of one thing: [burst] at once, then [perSecond]. Refilled from the clock rather than once
 * per tick, because it is asked on I/O threads.
 */
class AccountBudgets(
  private val perSecond: Float,
  private val burst: Float,
  private val clock: () -> Long = System::currentTimeMillis,
) {

  private class Bucket(var tokens: Float, var lastRefillMs: Long)

  private val buckets = ConcurrentHashMap<AccountId, Bucket>()

  /** @return false when [accountId] has nothing left to spend */
  fun spend(accountId: AccountId): Boolean {
    val bucket = buckets.computeIfAbsent(accountId) { Bucket(burst, clock()) }

    // Per bucket rather than over the map: two connections are never the same account, so they never contend.
    synchronized(bucket) {
      val now = clock()
      val refilled = bucket.tokens + (now - bucket.lastRefillMs) / 1000f * perSecond

      bucket.tokens = minOf(burst, refilled)
      bucket.lastRefillMs = now

      if (bucket.tokens < 1f) {
        return false
      }

      bucket.tokens -= 1f

      return true
    }
  }

  fun forget(accountId: AccountId) {
    buckets.remove(accountId)
  }
}
