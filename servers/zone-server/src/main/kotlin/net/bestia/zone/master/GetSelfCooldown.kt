package net.bestia.zone.master

import net.bestia.zone.session.MasterPresenceChangedEvent
import net.bestia.zone.util.AccountId
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Limits how often an account may ask who it is: every answer costs several queries and sends everything in view
 * again. A client asks once per master it selects, so the wait starts over with every change of presence.
 */
@Component
class GetSelfCooldown(
  private val clock: Clock = Clock.systemUTC(),
) {

  private val answeredAt = ConcurrentHashMap<AccountId, Instant>()

  /** @return whether [accountId] may be answered now, in which case the next answer has to wait */
  fun tryAnswer(accountId: AccountId): Boolean {
    val now = clock.instant()
    var isAnswered = false

    answeredAt.compute(accountId) { _, last ->
      isAnswered = last == null || Duration.between(last, now) >= COOLDOWN
      if (isAnswered) now else last
    }

    return isAnswered
  }

  @EventListener
  fun onPresenceChanged(event: MasterPresenceChangedEvent) {
    answeredAt.remove(event.accountId)
  }

  companion object {
    val COOLDOWN: Duration = Duration.ofSeconds(3)
  }
}
