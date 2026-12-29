package net.bestia.loadtest

import java.net.URI
import java.nio.file.Path
import java.time.Duration

data class LoadTestOptions(
  val host: String = "127.0.0.1",
  val port: Int = 8090,
  val metricsUrl: URI = URI("http://127.0.0.1:8092/metrics"),
  /** Player counts to hold, in order. A step of 0 measures the empty zone. */
  val steps: List<Int> = listOf(0, 50, 100, 200, 400),
  val connectsPerSecond: Int = 20,
  val settle: Duration = Duration.ofSeconds(30),
  val hold: Duration = Duration.ofSeconds(60),
  val behaviour: Behaviour = Behaviour.WALK,
  val spawn: SpawnChoice = SpawnChoice.SPREAD,
  val walkRadius: Long = 24,
  val moveInterval: Duration = Duration.ofSeconds(4),
  val firstAccountId: Long = 900_000,
  val jwtSecret: String = System.getenv("LOADTEST_JWT_SECRET") ?: DEV_JWT_SECRET,
  /** With the zone's pid the run forces a GC before reading the heap, and reads the resident set. */
  val zonePid: Long? = null,
  val csv: Path? = null,
  /** A directory for the zone's raw metrics at the start and end of each step, to attribute the cost later. */
  val metricsDump: Path? = null
) {

  /**
   * PLAY is a mix of hunters, shoppers, talkers and strollers, see `PlayerKind`. It needs masters that a PREPARE run
   * has equipped before.
   */
  enum class Behaviour {
    IDLE, WALK, PREPARE, PLAY;

    /** Whether the bots have to know what is around them. It costs the machine that runs them memory and CPU. */
    val seesTheWorld: Boolean
      get() = this == PREPARE || this == PLAY
  }

  /** SPREAD puts the players into every start town in turn, CROWD puts all of them into the first. */
  enum class SpawnChoice { SPREAD, CROWD }

  companion object {
    /** The public secret of zone-server's dev profile. */
    private const val DEV_JWT_SECRET = "your-secret-key-here-change-in-production"

    fun parse(args: Array<String>): LoadTestOptions {
      var options = LoadTestOptions()
      for (arg in args) {
        val (key, value) = arg.removePrefix("--").split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        options = when (key) {
          "host" -> options.copy(host = value)
          "port" -> options.copy(port = value.toInt())
          "metrics-url" -> options.copy(metricsUrl = URI(value))
          "steps" -> options.copy(steps = value.split(",").map { it.trim().toInt() })
          "connects-per-second" -> options.copy(connectsPerSecond = value.toInt())
          "settle-seconds" -> options.copy(settle = Duration.ofSeconds(value.toLong()))
          "hold-seconds" -> options.copy(hold = Duration.ofSeconds(value.toLong()))
          "behaviour" -> options.copy(behaviour = Behaviour.valueOf(value.uppercase()))
          "spawn" -> options.copy(spawn = SpawnChoice.valueOf(value.uppercase()))
          "walk-radius" -> options.copy(walkRadius = value.toLong())
          "move-interval-seconds" -> options.copy(moveInterval = Duration.ofSeconds(value.toLong()))
          "first-account" -> options.copy(firstAccountId = value.toLong())
          "jwt-secret" -> options.copy(jwtSecret = value)
          "zone-pid" -> options.copy(zonePid = value.toLong())
          "csv" -> options.copy(csv = Path.of(value))
          "metrics-dump" -> options.copy(metricsDump = Path.of(value))
          else -> throw IllegalArgumentException("Unknown option: $arg")
        }
      }
      return options
    }
  }
}
