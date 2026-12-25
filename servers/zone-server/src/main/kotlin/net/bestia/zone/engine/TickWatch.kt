package net.bestia.zone.engine

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.metrics.TickPulse
import org.springframework.boot.ExitCodeGenerator
import org.springframework.boot.SpringApplication
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.stereotype.Component
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Says where a stuck tick hangs, and ends the process when it stays stuck: nothing is saved while the world stands
 * still, and Docker starts an ended container again, but not an unhealthy one.
 *
 * On a thread of its own, as whatever blocks the tick may block the shared scheduler too.
 */
@Component
class TickWatch(
  private val pulse: TickPulse,
  private val config: WorldRulesConfig,
  context: ConfigurableApplicationContext,
  private val exit: () -> Unit = { endProcess(context) },
) {

  private val watcher = Executors.newSingleThreadScheduledExecutor { task ->
    Thread(task, "zone-tick-watch").apply { isDaemon = true }
  }

  private var isReported = false
  private var isEnding = false

  @PostConstruct
  fun start() {
    watcher.scheduleWithFixedDelay(::check, CHECK_SECONDS, CHECK_SECONDS, TimeUnit.SECONDS)
  }

  @PreDestroy
  fun stop() {
    watcher.shutdownNow()
  }

  fun check() {
    if (!pulse.isStuck()) {
      if (isReported) LOG.warn { "The tick runs again" }
      isReported = false
      return
    }

    val silence = pulse.silence()
    if (!isReported) {
      isReported = true
      LOG.error { "No tick for ${silence.toSeconds()} s, the world stands still. ${tickStack()}" }
    }

    if (config.endAfterStuckFor.isZero || silence < config.endAfterStuckFor || isEnding) return

    isEnding = true
    LOG.error { "No tick for ${silence.toSeconds()} s, ending the process" }
    // Not on this thread: closing the context stops it.
    Thread(exit, "zone-stuck-exit").start()
  }

  private fun tickStack(): String {
    val stack = Thread.getAllStackTraces().entries.firstOrNull { it.key.name == ZoneEngine.TICK_THREAD_NAME }?.value
      ?: return "Its thread has died."

    return stack.joinToString(separator = "\n  at ", prefix = "It hangs here:\n  at ")
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    const val CHECK_SECONDS = 5L

    /** EX_SOFTWARE. */
    const val EXIT_CODE = 70

    /** Closing the context saves what it can, but may wait for the very thing the tick hangs on. */
    const val CLOSE_SECONDS = 60L

    fun endProcess(context: ConfigurableApplicationContext) {
      val halt = Thread({
        TimeUnit.SECONDS.sleep(CLOSE_SECONDS)
        Runtime.getRuntime().halt(EXIT_CODE)
      }, "zone-stuck-halt")
      halt.isDaemon = true
      halt.start()

      exitProcess(SpringApplication.exit(context, ExitCodeGenerator { EXIT_CODE }))
    }
  }
}
