package net.bestia.login.zone

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.account.KickReason
import net.bestia.bus.contract.KickOrder
import net.bestia.bus.valkey.ValkeyStreamAppender
import net.bestia.login.account.AccountSessionsTerminatedEvent
import org.junit.jupiter.api.Test

class ZoneKickListenerTest {

  private val kickOrders = mockk<ValkeyStreamAppender<KickOrder>>()
  private val listener = ZoneKickListener(kickOrders)

  @Test
  fun `a kick Valkey could not take is sent once it is back, and only once`() {
    every { kickOrders.append(any()) } throws IllegalStateException("Valkey is down")
    listener.onSessionsTerminated(AccountSessionsTerminatedEvent(ACCOUNT, KickReason.GM_KICK))
    listener.sendAgain()

    every { kickOrders.append(any()) } returns "1-0"
    listener.sendAgain()
    listener.sendAgain()

    // The kick itself, the try while Valkey was still down, and the one that got through.
    verify(exactly = 3) { kickOrders.append(match { it.accountId == ACCOUNT }) }
  }

  private companion object {
    const val ACCOUNT = 7L
  }
}
