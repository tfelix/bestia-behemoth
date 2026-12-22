package net.bestia.zone.webclient.query

import io.mockk.every
import io.mockk.mockk
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.gamelog.GameLogTestDatabase
import net.bestia.zone.gamelog.persistence.GameLogReader
import net.bestia.zone.gamelog.persistence.GameLogSchema
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class GameLogQueriesTest {

  private val jdbc = JdbcTemplate(GameLogTestDatabase.open("game-log-queries"))
  private val schema = GameLogSchema(jdbc)
  private val masters = mockk<MasterRepository> { every { findAllById(any()) } returns emptyList() }
  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("apple") } returns APPLE
    every { idOf("nothing") } returns null
    every { identifierOf(APPLE) } returns "apple"
  }
  private val bestias = mockk<BestiaCatalogue> { every { find(44L)?.identifier } returns "blob" }
  private val queries =
    GameLogQueries(GameLogReader(jdbc, schema), masters, items, bestias, Clock.fixed(NOW, ZoneOffset.UTC))

  @BeforeEach
  fun emptyTables() {
    listOf("game_event", "master").forEach { jdbc.execute("DROP TABLE IF EXISTS $it") }
    jdbc.execute("CREATE TABLE master (id BIGINT PRIMARY KEY, name VARCHAR(40))")
    schema.afterPropertiesSet()
    jdbc.update("INSERT INTO master VALUES (1, 'Ayla')")
  }

  private fun logged(at: Instant, master: Long, kind: String = "ITEM", item: Long? = APPLE, subject: String? = null) {
    jdbc.update(
      "INSERT INTO game_event (happened_at, world_id, kind, master_id, item_id, subject, amount) VALUES (?, 1, ?, ?, ?, ?, 1)",
      LocalDateTime.ofInstant(at, ZoneOffset.UTC), kind, master, item, subject,
    )
  }

  @Test
  fun `a search for a master reaches back as far as the log, one for nothing only a day`() {
    logged(NOW.minusSeconds(40 * DAY), master = 1)
    logged(NOW.minusSeconds(60), master = 2, kind = "KILL", item = null, subject = "44")

    val ofAyla = queries.search(ZoneQuery.GameLog(masterName = "Ayla"))!!
    val latest = queries.search(ZoneQuery.GameLog())!!

    assertEquals(listOf("apple"), ofAyla.rows.map { it.item })
    assertEquals(NOW.minusSeconds(40 * DAY).toEpochMilli(), ofAyla.rows.single().epochMs)
    assertEquals(listOf("blob" to "#2"), latest.rows.map { it.subject to it.masterName })
  }

  @Test
  fun `the pages of a search neither repeat nor skip a row, also within one instant`() {
    repeat(250) { logged(NOW.minusSeconds(5L + it / 180), master = 1) }

    val seen = mutableListOf<Long>()
    var before: ZoneQuery.GameLog.Row? = null
    do {
      val page = queries.search(ZoneQuery.GameLog(masterName = "Ayla", before = before))!!
      seen += page.rows.map { it.id }
      before = page.rows.last().let { ZoneQuery.GameLog.Row(it.epochMs, it.id) }
    } while (page.hasMore)

    assertEquals(250, seen.size)
    assertEquals(250, seen.toSet().size)
  }

  @Test
  fun `a deleted master is found by its number, an unknown name or item is not`() {
    logged(NOW.minusSeconds(60), master = 2)

    assertEquals(1, queries.search(ZoneQuery.GameLog(masterName = "#2"))!!.rows.size)
    assertNull(queries.search(ZoneQuery.GameLog(masterName = "Nobody")))
    assertNull(queries.search(ZoneQuery.GameLog(item = "nothing")))
    assertNull(queries.search(ZoneQuery.GameLog(kind = "nothing")))
  }

  private companion object {
    const val APPLE = 5L
    const val DAY = 86_400L
    val NOW: Instant = Instant.parse("2026-12-22T01:00:00Z")
  }
}
