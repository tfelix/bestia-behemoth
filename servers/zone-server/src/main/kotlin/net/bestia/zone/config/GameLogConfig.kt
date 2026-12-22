package net.bestia.zone.config

import org.springframework.boot.context.properties.ConfigurationProperties

/** The log of what happens in the game. See bestia-docs, `server/services/game-log.md`. */
@ConfigurationProperties(prefix = "game-log")
data class GameLogConfig(
  /** Older days are deleted. The privacy notice names this number, so change both. */
  val retentionDays: Int = 90,
  /** Events waiting to be written; more are dropped and counted, because the tick may not wait for the database. */
  val queueCapacity: Int = 100_000,
  val rowsPerFlush: Int = 5_000,
) {
  init {
    require(retentionDays > 0) { "game-log.retention-days must be positive, was $retentionDays" }
    require(queueCapacity > 0) { "game-log.queue-capacity must be positive, was $queueCapacity" }
    require(rowsPerFlush > 0) { "game-log.rows-per-flush must be positive, was $rowsPerFlush" }
  }
}
