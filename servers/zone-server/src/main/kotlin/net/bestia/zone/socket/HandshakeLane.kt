package net.bestia.zone.socket

import jakarta.annotation.PreDestroy
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Checks login tokens. Not on the event loop: the check asks the bus whether another node has seen the token, and
 * every player whose connection shares that loop would wait with it. With no [threads] it checks at once (tests).
 */
@Component
@Profile("!no-socket")
class HandshakeLane(threads: Int = 4) {

  private val started = AtomicInteger()

  private val pool: ExecutorService? = if (threads == 0) {
    null
  } else {
    Executors.newFixedThreadPool(threads) { r ->
      Thread(r, "zone-handshake-${started.getAndIncrement()}").apply { isDaemon = true }
    }
  }

  fun execute(check: () -> Unit) {
    if (pool == null) check() else pool.execute(check)
  }

  @PreDestroy
  fun shutdown() {
    pool?.shutdownNow()
  }
}
