package net.bestia.zone.gamelog.persistence

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Gives each day of the log its own partition ahead of time, and drops whole days that are past keeping. */
@Repository
class GameLogDays(private val jdbc: JdbcTemplate, private val schema: GameLogSchema) {

  /** @return how many partitions, or without partitions how many rows, went */
  fun dropBefore(oldestKept: LocalDate): Int {
    if (!schema.isPartitioned) {
      return jdbc.update("DELETE FROM game_event WHERE happened_at < ?", oldestKept.atStartOfDay())
    }

    val expired = days().filter { it < oldestKept }
    expired.forEach { jdbc.execute("ALTER TABLE game_event DROP PARTITION ${nameOf(it)}") }

    return expired.size
  }

  /** Rows of a day without a partition go into the rest partition, so a server that was off loses nothing. */
  fun prepareUntil(lastDay: LocalDate, today: LocalDate) {
    if (!schema.isPartitioned) return

    val first = days().maxOrNull()?.plusDays(1)?.let { maxOf(it, today) } ?: today
    val missing = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= lastDay }.toList()
    if (missing.isEmpty()) return

    val partitions = missing.joinToString(",") { "PARTITION ${nameOf(it)} VALUES LESS THAN (TO_DAYS('${it.plusDays(1)}'))" }
    val rest = "PARTITION ${GameLogSchema.REST} VALUES LESS THAN MAXVALUE"
    jdbc.execute("ALTER TABLE game_event REORGANIZE PARTITION ${GameLogSchema.REST} INTO ($partitions,$rest)")
  }

  private fun days(): List<LocalDate> {
    return jdbc.queryForList(PARTITIONS, String::class.java)
      .filter { it != GameLogSchema.REST }
      .map { LocalDate.parse(it.removePrefix(PREFIX), NAME) }
  }

  private fun nameOf(day: LocalDate): String {
    return PREFIX + day.format(NAME)
  }

  private companion object {
    const val PREFIX = "p"
    const val PARTITIONS = "SELECT partition_name FROM information_schema.partitions " +
      "WHERE table_schema = DATABASE() AND table_name = 'game_event' AND partition_name IS NOT NULL"
    val NAME: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
  }
}
