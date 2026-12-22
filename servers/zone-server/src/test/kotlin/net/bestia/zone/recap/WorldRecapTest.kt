package net.bestia.zone.recap

import io.mockk.every
import io.mockk.mockk
import net.bestia.bus.contract.ZoneAnswer.Fact
import net.bestia.bus.contract.ZoneAnswer.GameDay
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.gamelog.Derivation
import net.bestia.zone.gamelog.GameLogTestDatabase
import net.bestia.zone.gamelog.Highlight
import net.bestia.zone.gamelog.Tally
import net.bestia.zone.gamelog.persistence.GameLogReader
import net.bestia.zone.gamelog.persistence.GameLogSchema
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate

class WorldRecapTest {

  private val jdbc = JdbcTemplate(GameLogTestDatabase.open("world-recap"))
  private val schema = GameLogSchema(jdbc)
  private val bestias = mockk<BestiaCatalogue> { every { find(BLOB)?.identifier } returns "blob" }
  private val recap = WorldRecap(GameLogReader(jdbc, schema), bestias, mockk(), mockk())

  @BeforeEach
  fun twoMasters() {
    listOf("world_tally", "world_highlight", "master").forEach { jdbc.execute("DROP TABLE IF EXISTS $it") }
    jdbc.execute("CREATE TABLE master (id BIGINT PRIMARY KEY, name VARCHAR(40))")
    schema.afterPropertiesSet()
    jdbc.update("INSERT INTO master VALUES (?, 'Ayla'), (?, 'Bran')", AYLA, BRAN)
  }

  private fun counted(tally: Tally, owner: Long, amount: Long, subject: String = Derivation.ONLY, world: Long = WORLD) {
    jdbc.update("INSERT INTO world_tally (world_id, kind, owner_id, subject, amount) VALUES (?, ?, ?, ?, ?)", world, tally.name, owner, subject, amount)
  }

  private fun remembered(highlight: Highlight, owner: Long, day: Long, subject: String, detail: String? = null, slot: Long = 0, ended: Long? = null) {
    jdbc.update(
      "INSERT INTO world_highlight (world_id, kind, subject, slot, owner_id, game_day, ended_game_day, detail) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
      WORLD, highlight.name, subject, slot, owner, day, ended, detail,
    )
  }

  private fun List<Fact>.of(kind: Enum<*>): List<Fact> {
    return filter { it.kind == kind.name }
  }

  @Test
  fun `the world tells who did the most, and only a master itself reads its deaths`() {
    counted(Tally.KILLS, AYLA, 30, "$BLOB")
    counted(Tally.KILLS, AYLA, 5, "8")
    counted(Tally.KILLS, BRAN, 32, "$BLOB")
    counted(Tally.KILLS, AYLA, 999, "$BLOB", world = WORLD + 1)
    counted(Tally.DEATHS, BRAN, 7, "$BLOB")

    val world = recap.ofWorld(WORLD)
    val bran = recap.ofMaster(WORLD, BRAN)

    assertEquals(listOf(Fact("MOST_KILLS", listOf("Ayla"), amount = 35)), world.of(RecapRecord.MOST_KILLS))
    assertEquals("blob" to "Bran", world.of(RecapRecord.MOST_KILLS_OF_SPECIES).single().let { it.subject to it.holders.single() })
    assertTrue(world.of(RecapRecord.MOST_DEATHS).isEmpty())
    assertEquals(Fact("NEMESIS", listOf("Bran"), "blob", amount = 7, place = 0), bran.of(RecapRecord.NEMESIS).single())
  }

  @Test
  fun `a GM reads every number with the places after the first`() {
    counted(Tally.DEATHS, AYLA, 2)
    counted(Tally.DEATHS, BRAN, 7)

    val deaths = recap.ofWorldInFull(WORLD).of(RecapRecord.MOST_DEATHS)

    assertEquals(listOf("Bran" to 1, "Ayla" to 2), deaths.map { it.holders.single() to it.place })
  }

  @Test
  fun `everybody who beat a world boss stands in one fact, a deleted master without a name`() {
    listOf(AYLA, DELETED, BRAN).forEach { remembered(Highlight.WORLD_BOSS_SLAIN, it, day = 125, "$BLOB", slot = it) }

    val fact = recap.ofWorld(WORLD).of(Highlight.WORLD_BOSS_SLAIN).single()

    assertEquals(setOf("Ayla", "", "Bran"), fact.holders.toSet())
    assertEquals(GameDay(2, 1, 6), fact.day)
  }

  @Test
  fun `only the first town is the first, and the oldest is one that still stands`() {
    remembered(Highlight.TOWN_FOUNDED, AYLA, 3, "71", "Ashfen", ended = 40)
    remembered(Highlight.TOWN_FOUNDED, BRAN, 9, "72", "Birkholt")

    val world = recap.ofWorld(WORLD)
    val bran = recap.ofMaster(WORLD, BRAN)

    assertEquals("Ashfen", world.of(Highlight.TOWN_FOUNDED).single().name)
    assertEquals("Birkholt", world.single { it.kind == "OLDEST_TOWN" }.name)
    assertEquals(2, bran.of(Highlight.TOWN_FOUNDED).single().place)
  }

  @Test
  fun `the last day names who was in the world on it`() {
    counted(Tally.LAST_SEEN, AYLA, 200)
    counted(Tally.LAST_SEEN, BRAN, 140)

    val fact = recap.ofWorld(WORLD).single { it.kind == WorldRecap.LAST_DAY }

    assertEquals(listOf("Ayla"), fact.holders)
  }

  private companion object {
    const val WORLD = 4L
    const val AYLA = 1L
    const val BRAN = 2L
    const val DELETED = 3L
    const val BLOB = 44L
  }
}
