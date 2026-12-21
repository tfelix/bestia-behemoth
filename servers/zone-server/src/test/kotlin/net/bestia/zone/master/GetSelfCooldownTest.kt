package net.bestia.zone.master

import net.bestia.zone.breeding.MovableClock
import net.bestia.zone.session.MasterPresenceChangedEvent
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GetSelfCooldownTest {

  private val clock = MovableClock(Instant.EPOCH)
  private val sut = GetSelfCooldown(clock)

  @Test
  fun `the next answer waits, and a refused request does not make it wait longer`() {
    assertTrue(sut.tryAnswer(ACCOUNT))
    clock.advance(GetSelfCooldown.COOLDOWN.minusMillis(1))
    assertFalse(sut.tryAnswer(ACCOUNT))

    clock.advance(java.time.Duration.ofMillis(1))

    assertTrue(sut.tryAnswer(ACCOUNT))
  }

  @Test
  fun `one account's wait is not another's`() {
    sut.tryAnswer(ACCOUNT)

    assertTrue(sut.tryAnswer(ACCOUNT + 1))
  }

  /** A relog or a reconnect within the wait builds the game scene anew, and the client has nothing without the answer. */
  @Test
  fun `a master selected again is answered at once`() {
    sut.tryAnswer(ACCOUNT)

    sut.onPresenceChanged(MasterPresenceChangedEvent(this, ACCOUNT, masterId = 5L, online = true))

    assertTrue(sut.tryAnswer(ACCOUNT))
  }

  private companion object {
    const val ACCOUNT = 1L
  }
}
