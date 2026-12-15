package net.bestia.loadtest

import java.time.Duration

class BotFleet(
  private val options: LoadTestOptions,
  private val counters: FleetCounters
) {

  private val tokens = LoginTokens(options.jwtSecret)
  private val bots = ArrayList<Bot>()

  /** Connects more bots, a few per second so the login burst does not become the thing measured. */
  fun growTo(players: Int) {
    val pause = Duration.ofSeconds(1).toMillis() / options.connectsPerSecond
    while (bots.size < players) {
      val bot = Bot(bots.size, options, tokens, counters)
      bots.add(bot)
      bot.start()
      Thread.sleep(pause)
    }
  }

  fun stop() {
    bots.forEach { it.stop() }
  }
}
