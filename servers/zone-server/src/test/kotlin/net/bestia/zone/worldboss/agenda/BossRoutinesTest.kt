package net.bestia.zone.worldboss.agenda

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldBoss
import net.bestia.zone.bestia.BestiaCatalogue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BossRoutinesTest {

  private val bestias = mockk<BestiaCatalogue> {
    every { byId(any()) } answers {
      mockk { every { identifier } returns WorldBoss.entries[firstArg<Long>().toInt()].identifier }
    }
  }
  private val sut = BossRoutines(bestias)

  @Test
  fun `every world boss has a day that brings it out and home again`() {
    sut.load()

    WorldBoss.entries.forEach { boss ->
      val routine = sut.of(boss.ordinal.toLong())
      val day = (0..23).map(routine::activityAt)

      assertEquals(boss.identifier, routine.species)
      assertTrue(BossActivity.REST in day && BossActivity.PATROL in day && BossActivity.HUNT in day, "$boss: $day")
    }
  }

  @Test
  fun `the night belongs to the last entry of the day before`() {
    load("[{ from: 5, does: PATROL }, { from: 21, does: REST }]")
    val routine = sut.of(0)

    assertEquals(BossActivity.REST, routine.activityAt(2))
    assertEquals(BossActivity.PATROL, routine.activityAt(5))
    assertEquals(BossActivity.REST, routine.activityAt(23))
  }

  @Test
  fun `a day without rest, out of order or with a raid in it stops the boot`() {
    listOf(
      "[{ from: 5, does: PATROL }]",
      "[{ from: 21, does: REST }, { from: 5, does: PATROL }]",
      "[{ from: 5, does: RAID }, { from: 21, does: REST }]",
    ).forEach { day ->
      assertThrows<IllegalArgumentException>(day) { load(day) }
    }
  }

  private fun load(day: String) {
    val yaml = """
      bosses:
        - species: ${WorldBoss.entries.first().identifier}
          territory-metres: 500
          day: $day
          raids: { min-days: 4, max-days: 7, buildings: 3 }
    """.trimIndent()

    sut.load(yaml.byteInputStream())
  }
}
