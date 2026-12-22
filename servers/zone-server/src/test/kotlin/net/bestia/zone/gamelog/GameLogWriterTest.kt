package net.bestia.zone.gamelog

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.config.GameLogConfig
import net.bestia.zone.gamelog.persistence.GameLogDays
import net.bestia.zone.gamelog.persistence.GameLogSchema
import net.bestia.zone.gamelog.persistence.GameLogStore
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.time.ZoneOffset

class GameLogWriterTest {

  private val dataSource = GameLogTestDatabase.open("game-log")
  private val jdbc = JdbcTemplate(dataSource)
  private val transactions = TransactionTemplate(JdbcTransactionManager(dataSource))
  private val schema = GameLogSchema(jdbc)
  private val whereabouts = Whereabouts()
  private val worldService = mockk<WorldService> {
    every { isLoaded } returns true
    every { record.id } returns WORLD
  }
  private val gameClock = mockk<BestiaClock> { every { now().absoluteDay } returns 12.6 }
  private val writer = GameLogWriter(
    GameLogConfig(rowsPerFlush = 10), GameLogStore(jdbc, schema), whereabouts, worldService, gameClock,
    AsyncJobExecutor(), transactions,
  )

  @BeforeEach
  fun emptyTables() {
    jdbc.execute("CREATE TABLE IF NOT EXISTS master (id BIGINT PRIMARY KEY, name VARCHAR(40))")
    listOf("game_event", "world_tally", "world_highlight", "master").forEach { jdbc.execute("DROP TABLE IF EXISTS $it") }
    jdbc.execute("CREATE TABLE master (id BIGINT PRIMARY KEY, name VARCHAR(40))")
    schema.afterPropertiesSet()
  }

  private fun count(table: String): Long {
    return jdbc.queryForObject("SELECT COUNT(*) FROM $table", Long::class.java)!!
  }

  private fun tally(tally: Tally, owner: Long, subject: String = Derivation.ONLY): Long? {
    return jdbc.queryForList(
      "SELECT amount FROM world_tally WHERE world_id = ? AND kind = ? AND owner_id = ? AND subject = ?",
      Long::class.java, WORLD, tally.name, owner, subject,
    ).firstOrNull()
  }

  @Test
  fun `every kill is a row, their sum is a tally and the first is remembered`() {
    repeat(25) { writer.record(GameEvent(GameEventKind.KILL, 1, subject = "44", amount = 3)) }
    writer.record(GameEvent(GameEventKind.KILL, 2, subject = "44", amount = 3))
    writer.flush()
    writer.record(GameEvent(GameEventKind.KILL, 1, subject = "44", amount = 3))
    writer.flush()

    assertEquals(27, count("game_event"))
    assertEquals(26, tally(Tally.KILLS, 1, "44"))
    assertEquals(1, tally(Tally.KILLS, 2, "44"))
    val first = jdbc.queryForMap("SELECT owner_id, game_day FROM world_highlight WHERE kind = 'SPECIES_SLAIN'")
    assertEquals(listOf(1L, 12L), listOf(first["owner_id"], first["game_day"]))
    assertEquals(27, writer.writtenEvents)
  }

  @Test
  fun `the highest level stays, and walking leaves no rows`() {
    listOf(9L, 11L, 10L).forEach { writer.record(GameEvent(GameEventKind.LEVEL_UP, 1, amount = it)) }
    repeat(3) { writer.record(GameEvent(GameEventKind.TRAVELLED, 1, amount = 70)) }
    writer.flush()
    writer.record(GameEvent(GameEventKind.LEVEL_UP, 1, amount = 4))
    writer.flush()

    assertEquals(11, tally(Tally.LEVEL, 1))
    assertEquals(210, tally(Tally.METRES_WALKED, 1))
    assertEquals(4, count("game_event"))
  }

  @Test
  fun `an event without a place happened where the master was seen last`() {
    whereabouts.seen(1, Vec3L(10, -20, 3))
    writer.record(GameEvent(GameEventKind.CRAFT, 1, itemId = 5))
    writer.flush()

    val row = jdbc.queryForMap("SELECT x, y, z FROM game_event")
    assertEquals(listOf(10L, -20L, 3L), row.values.toList())
  }

  @Test
  fun `a rolled back change leaves nothing in the log`() {
    transactions.executeWithoutResult { status ->
      writer.recordWithin(listOf(GameEvent(GameEventKind.ITEM, 1, itemId = 5)))
      status.setRollbackOnly()
    }
    assertEquals(0, count("game_event"))

    transactions.executeWithoutResult { writer.recordWithin(listOf(GameEvent(GameEventKind.ITEM, 1, itemId = 5))) }
    assertEquals(1, count("game_event"))
  }

  @Test
  fun `everybody who slew a world boss has a place in it`() {
    listOf(3L, 1L, 2L).forEach { writer.record(GameEvent(GameEventKind.WORLD_BOSS_SLAIN, it, subject = "9")) }
    writer.flush()

    assertEquals(3, count("world_highlight"))
  }

  @Test
  fun `a stronghold is held until it is lost and can be taken again`() {
    writer.record(GameEvent(GameEventKind.STRONGHOLD_FOUNDED, null, subject = "3", detail = "2/Karst"))
    writer.record(GameEvent(GameEventKind.STRONGHOLD_LOST, null, subject = "3", detail = "2/Karst"))
    writer.record(GameEvent(GameEventKind.STRONGHOLD_CAPTURED, null, subject = "4", detail = "2/Karst"))
    writer.flush()

    val held = jdbc.queryForList("SELECT owner_id FROM world_highlight WHERE ended_game_day IS NULL", Long::class.java)
    assertEquals(listOf(4L), held)
  }

  @Test
  fun `a work in the hands of somebody else counts for its maker once`() {
    jdbc.update("INSERT INTO master (id, name) VALUES (7, 'Wieland')")
    listOf(1L, 1L, 2L, 7L).forEach { writer.record(GameEvent(GameEventKind.WORK_HELD, it, detail = "Wieland")) }
    writer.flush()

    assertEquals(1, tally(Tally.WORKS_HELD_BY, 7, "1"))
    assertEquals(1, tally(Tally.WORKS_HELD_BY, 7, "2"))
    assertEquals(null, tally(Tally.WORKS_HELD_BY, 7, "7"))
  }

  @Test
  fun `days past keeping go and later days stay`() {
    val today = LocalDate.now(ZoneOffset.UTC)
    val days = GameLogDays(jdbc, schema)
    days.prepareUntil(today.plusDays(2), today.minusDays(3))
    days.prepareUntil(today.plusDays(3), today)
    listOf(3L, 2L, 0L).forEach {
      jdbc.update(
        "INSERT INTO game_event (happened_at, world_id, kind, amount) VALUES (?, 1, 'KILL', 1)",
        today.minusDays(it).atTime(23, 59),
      )
    }

    days.dropBefore(today.minusDays(2))

    assertEquals(2, count("game_event"))
  }

  private companion object {
    const val WORLD = 1L
  }
}
