package net.bestia.zone.gamelog.persistence

import net.bestia.zone.gamelog.Derived
import net.bestia.zone.gamelog.StampedEvent
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Writes the game log. Every call belongs into a transaction of the caller. */
@Repository
class GameLogStore(private val jdbc: JdbcTemplate, @Suppress("unused") private val schema: GameLogSchema) {

  /** Several rows per statement, which is what makes a flush of thousands cheap. */
  fun append(events: List<StampedEvent>) {
    events.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
      val rows = chunk.joinToString(",") { ROW }
      val values = chunk.flatMap(::valuesOf)
      jdbc.update("$INSERT_EVENT $rows", *values.toTypedArray())
    }
  }

  /** Sorted by the caller's key order, so two nodes flushing at once lock the rows in the same order. */
  fun addTallies(worldId: Long, counts: Collection<Derived.Count>) {
    val sorted = counts.sortedWith(compareBy({ it.tally.name }, { it.ownerId }, { it.subject }))
    val (highest, summed) = sorted.partition { it.tally.highest }
    addTallies(worldId, summed, ADD_TO_TALLY)
    addTallies(worldId, highest, RAISE_TALLY)
  }

  private fun addTallies(worldId: Long, counts: List<Derived.Count>, sql: String) {
    if (counts.isEmpty()) return

    jdbc.batchUpdate(sql, counts.map { arrayOf<Any>(worldId, it.tally.name, it.ownerId, it.subject.take(SUBJECT), it.amount) })
  }

  /** Whoever is first keeps the row; everybody later is ignored. */
  fun addFirst(worldId: Long, day: Long, first: Derived.First) {
    val slot = if (first.shared) first.ownerId else 0L
    jdbc.update(
      INSERT_HIGHLIGHT, worldId, first.highlight.name, first.subject.take(SUBJECT), slot, first.ownerId, day,
      first.detail?.take(DETAIL),
    )
  }

  fun end(worldId: Long, day: Long, ended: Derived.Ended) {
    jdbc.update(END_HIGHLIGHT, day, worldId, ended.highlight.name, ended.subjectPattern)
  }

  fun masterIdOf(name: String): Long? {
    return jdbc.queryForList("SELECT id FROM master WHERE name = ?", Long::class.java, name).firstOrNull()
  }

  private fun valuesOf(stamped: StampedEvent): List<Any?> {
    val event = stamped.event
    return listOf(
      utc(stamped.happenedAt), stamped.worldId, event.kind.name, event.masterId, event.otherMasterId,
      event.subject?.take(SUBJECT), event.itemId, event.itemInstanceId, event.amount, event.cause?.take(CAUSE),
      event.detail?.take(DETAIL), event.at?.x, event.at?.y, event.at?.z,
    )
  }

  companion object {
    private const val ROWS_PER_STATEMENT = 100
    private const val SUBJECT = 48
    private const val CAUSE = 24
    private const val DETAIL = 160

    private const val INSERT_EVENT = "INSERT INTO game_event (happened_at, world_id, kind, master_id, other_master_id, " +
      "subject, item_id, item_instance_id, amount, cause, detail, x, y, z) VALUES"
    private const val ROW = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?)"

    private const val INSERT_TALLY = "INSERT INTO world_tally (world_id, kind, owner_id, subject, amount) VALUES (?,?,?,?,?) " +
      "ON DUPLICATE KEY UPDATE amount = "
    private const val ADD_TO_TALLY = "${INSERT_TALLY}amount + VALUES(amount)"
    private const val RAISE_TALLY = "${INSERT_TALLY}GREATEST(amount, VALUES(amount))"

    private const val INSERT_HIGHLIGHT = "INSERT IGNORE INTO world_highlight " +
      "(world_id, kind, subject, slot, owner_id, game_day, detail) VALUES (?,?,?,?,?,?,?)"
    private const val END_HIGHLIGHT = "UPDATE world_highlight SET ended_game_day = ? " +
      "WHERE world_id = ? AND kind = ? AND subject LIKE ? AND ended_game_day IS NULL"

    /** The log is in UTC whatever zone the database or this server is in. */
    fun utc(instant: Instant): LocalDateTime {
      return LocalDateTime.ofInstant(instant, ZoneOffset.UTC)
    }

    fun instantOf(column: Timestamp): Instant {
      return column.toLocalDateTime().toInstant(ZoneOffset.UTC)
    }
  }
}
