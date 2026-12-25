package net.bestia.zone.engine

import io.mockk.mockk
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.metrics.TickPulse
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TickWatchTest {

  private var now = 0L
  private val pulse = TickPulse { now }
  private val ended = CountDownLatch(1)

  @Test
  fun `a tick that stays stuck ends the process`() {
    val watch = watch(endAfter = Duration.ofMinutes(2))
    pulse.beat()

    now += Duration.ofSeconds(119).toNanos()
    watch.check()
    assertEquals(1, ended.count, "it may still recover")

    now += Duration.ofSeconds(1).toNanos()
    watch.check()
    assertTrue(ended.await(5, TimeUnit.SECONDS))
  }

  @Test
  fun `a tick that was only slow, a stopped one and a debugged one do not`() {
    val watch = watch(endAfter = Duration.ofMinutes(2))
    pulse.beat()
    now += Duration.ofSeconds(100).toNanos()
    pulse.beat()
    now += Duration.ofSeconds(100).toNanos()
    watch.check()

    pulse.rest()
    now += Duration.ofHours(1).toNanos()
    watch.check()

    pulse.beat()
    now += Duration.ofHours(1).toNanos()
    watch(endAfter = Duration.ZERO).check()

    assertEquals(1, ended.count)
  }

  private fun watch(endAfter: Duration): TickWatch {
    return TickWatch(pulse, WorldRulesConfig(tickRate = 20, endAfterStuckFor = endAfter), mockk(), ended::countDown)
  }
}
