package net.bestia.zone.gamelog.persistence

import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.Highlight
import net.bestia.zone.gamelog.Tally
import net.bestia.zone.gamelog.persistence.GameLogStore.Companion.instantOf
import net.bestia.zone.gamelog.persistence.GameLogStore.Companion.utc
import net.bestia.zone.geometry.Vec3L
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant

/** Reads the game log and what was counted from it. */
@Repository
class GameLogReader(private val jdbc: JdbcTemplate, @Suppress("unused") private val schema: GameLogSchema) {

  /** @param subject set where one row of a tally counts, not the sum over all of the owner's */
  data class Standing(val ownerId: Long, val amount: Long, val subject: String? = null)

  data class HighlightRow(
    val highlight: Highlight,
    val subject: String,
    val ownerId: Long,
    val gameDay: Long,
    val endedGameDay: Long?,
    val detail: String?,
  )

  data class EventRow(
    val id: Long,
    val happenedAt: Instant,
    val kind: String,
    val masterId: Long?,
    val otherMasterId: Long?,
    val subject: String?,
    val itemId: Long?,
    val itemInstanceId: Long?,
    val amount: Long,
    val cause: String?,
    val detail: String?,
    val at: Vec3L?,
  )

  /** What to look for; every field that is set narrows it. [before] is the last row of the page before. */
  data class Search(
    val masterId: Long? = null,
    val itemId: Long? = null,
    val itemInstanceId: Long? = null,
    val kind: GameEventKind? = null,
    val from: Instant? = null,
    val to: Instant? = null,
    val before: Position? = null,
  ) {
    data class Position(val happenedAt: Instant, val id: Long)
  }

  fun highestSums(worldId: Long, tally: Tally, places: Int): List<Standing> {
    return jdbc.query(
      "SELECT owner_id, SUM(amount) AS total FROM world_tally WHERE world_id = ? AND kind = ? " +
        "GROUP BY owner_id ORDER BY total DESC, owner_id LIMIT ?",
      { row, _ -> Standing(row.getLong(1), row.getLong(2)) }, worldId, tally.name, places,
    )
  }

  fun highestRows(worldId: Long, tally: Tally, places: Int): List<Standing> {
    return jdbc.query(
      "SELECT owner_id, amount, subject FROM world_tally WHERE world_id = ? AND kind = ? " +
        "ORDER BY amount DESC, owner_id, subject LIMIT ?",
      { row, _ -> Standing(row.getLong(1), row.getLong(2), row.getString(3)) }, worldId, tally.name, places,
    )
  }

  /** Who has the most different subjects. */
  fun mostSubjects(worldId: Long, tally: Tally, places: Int): List<Standing> {
    return jdbc.query(
      "SELECT owner_id, COUNT(*) AS total FROM world_tally WHERE world_id = ? AND kind = ? " +
        "GROUP BY owner_id ORDER BY total DESC, owner_id LIMIT ?",
      { row, _ -> Standing(row.getLong(1), row.getLong(2)) }, worldId, tally.name, places,
    )
  }

  /** How many owners each subject has. */
  fun ownersPerSubject(worldId: Long, tally: Tally): Map<String, Long> {
    return jdbc.query(
      "SELECT subject, COUNT(*) FROM world_tally WHERE world_id = ? AND kind = ? GROUP BY subject",
      { row, _ -> row.getString(1) to row.getLong(2) }, worldId, tally.name,
    ).toMap()
  }

  fun ownersOf(worldId: Long, tally: Tally, subject: String, most: Int): List<Long> {
    return jdbc.queryForList(
      "SELECT owner_id FROM world_tally WHERE world_id = ? AND kind = ? AND subject = ? ORDER BY owner_id LIMIT ?",
      Long::class.java, worldId, tally.name, subject, most,
    )
  }

  /** Everything counted for [ownerId], highest first. */
  fun talliesOf(worldId: Long, ownerId: Long): Map<Tally, List<Standing>> {
    val kinds = Tally.entries.filterNot { it.ofGuild }
    return jdbc.query(
      "SELECT kind, amount, subject FROM world_tally WHERE world_id = ? AND kind IN (${marks(kinds)}) AND owner_id = ? " +
        "ORDER BY amount DESC, subject",
      { row, _ -> Tally.valueOf(row.getString(1)) to Standing(ownerId, row.getLong(2), row.getString(3)) },
      worldId, *kinds.map { it.name }.toTypedArray(), ownerId,
    ).groupBy({ it.first }, { it.second })
  }

  fun highlights(worldId: Long): List<HighlightRow> {
    return jdbc.query(
      "SELECT kind, subject, owner_id, game_day, ended_game_day, detail FROM world_highlight WHERE world_id = ? " +
        "ORDER BY game_day, kind, subject, slot",
      { row, _ ->
        HighlightRow(
          Highlight.valueOf(row.getString(1)), row.getString(2), row.getLong(3), row.getLong(4),
          longOrNull(row, "ended_game_day"), row.getString(6),
        )
      },
      worldId,
    )
  }

  /** Newest first. */
  fun search(search: Search, most: Int): List<EventRow> {
    val clauses = mutableListOf<Pair<String, List<Any>>>()
    search.masterId?.let { clauses += "master_id = ?" to listOf(it) }
    search.itemId?.let { clauses += "item_id = ?" to listOf(it) }
    search.itemInstanceId?.let { clauses += "item_instance_id = ?" to listOf(it) }
    search.kind?.let { clauses += "kind = ?" to listOf(it.name) }
    search.from?.let { clauses += "happened_at >= ?" to listOf(utc(it)) }
    search.to?.let { clauses += "happened_at < ?" to listOf(utc(it)) }
    search.before?.let {
      // The first half alone lets the database skip the days after the page.
      clauses += "happened_at <= ? AND (happened_at < ? OR id < ?)" to listOf(utc(it.happenedAt), utc(it.happenedAt), it.id)
    }
    val where = if (clauses.isEmpty()) "" else clauses.joinToString(" AND ", prefix = "WHERE ") { "(${it.first})" }

    return jdbc.query(
      "SELECT * FROM game_event $where ORDER BY happened_at DESC, id DESC LIMIT ?",
      { row, _ -> eventOf(row) },
      *clauses.flatMap { it.second }.toTypedArray(), most,
    )
  }

  private fun eventOf(row: ResultSet): EventRow {
    val x = longOrNull(row, "x")
    return EventRow(
      id = row.getLong("id"),
      happenedAt = instantOf(row.getTimestamp("happened_at")),
      kind = row.getString("kind"),
      masterId = longOrNull(row, "master_id"),
      otherMasterId = longOrNull(row, "other_master_id"),
      subject = row.getString("subject"),
      itemId = longOrNull(row, "item_id"),
      itemInstanceId = longOrNull(row, "item_instance_id"),
      amount = row.getLong("amount"),
      cause = row.getString("cause"),
      detail = row.getString("detail"),
      at = x?.let { Vec3L(it, row.getLong("y"), row.getLong("z")) },
    )
  }

  fun masterIdOf(name: String): Long? {
    return jdbc.queryForList("SELECT id FROM master WHERE name = ?", Long::class.java, name).firstOrNull()
  }

  /** The masters among [ids] that still exist, by id. */
  fun masterNames(ids: Collection<Long>): Map<Long, String> {
    return ids.distinct().chunked(IDS_PER_QUERY).flatMap { chunk ->
      jdbc.query(
        "SELECT id, name FROM master WHERE id IN (${marks(chunk)})",
        { row, _ -> row.getLong(1) to row.getString(2) }, *chunk.toTypedArray(),
      )
    }.toMap()
  }

  private fun marks(values: Collection<*>): String {
    return values.joinToString(",") { "?" }
  }

  private fun longOrNull(row: ResultSet, column: String): Long? {
    return row.getLong(column).takeUnless { row.wasNull() }
  }

  private companion object {
    const val IDS_PER_QUERY = 500
  }
}
