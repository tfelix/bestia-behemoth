package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Domain
import net.bestia.zone.world.time.Season
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DomainCustomsTest {

  @Test
  fun `every season holds some feasts`() {
    val bySeason = Domain.entries.groupBy { DomainCustoms.of(it).feastSeason }

    assertEquals(Season.entries.toSet(), bySeason.keys)
  }

  @Test
  fun `every blessing theme serves three or four domains`() {
    val byTheme = Domain.entries.groupBy { DomainCustoms.of(it).blessing }

    assertEquals(BlessingTheme.entries.toSet(), byTheme.keys)
    assertTrue(byTheme.values.all { it.size in 3..4 })
  }
}
