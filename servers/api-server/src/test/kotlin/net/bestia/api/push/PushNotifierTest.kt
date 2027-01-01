package net.bestia.api.push

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PushNotifierTest {

  private val subscription = PushSubscription(1, "https://fcm.googleapis.com/fcm/send/a", "hash", "key", "secret")
  private val subscriptions = mockk<PushSubscriptionRepository>(relaxed = true) {
    every { findAllByAccountId(1) } returns listOf(subscription)
    every { save(any<PushSubscription>()) } answers { firstArg() }
  }
  private var outcome = WebPushSender.Outcome.FAILED
  private val sut = PushNotifier(
    events = mockk(relaxed = true),
    directory = mockk(relaxed = true),
    sessions = mockk(relaxed = true),
    subscriptions = subscriptions,
    preferences = mockk(relaxed = true),
    sender = { _, _ -> outcome },
    properties = mockk(relaxed = true),
    bus = mockk(relaxed = true),
    metrics = mockk(relaxed = true),
  )

  @Test
  fun `a subscription survives a push service that is down for a while`() {
    sut.sendTest(1)
    assertNotNull(subscription.failingSince)

    subscription.failingSince = LocalDateTime.now().minusDays(2)
    sut.sendTest(1)
    verify(exactly = 0) { subscriptions.delete(any()) }

    outcome = WebPushSender.Outcome.DELIVERED
    sut.sendTest(1)
    assertNull(subscription.failingSince)
  }

  @Test
  fun `a subscription that has failed for days is dropped`() {
    subscription.failingSince = LocalDateTime.now().minusDays(4)

    sut.sendTest(1)

    verify(exactly = 1) { subscriptions.delete(subscription) }
  }
}
