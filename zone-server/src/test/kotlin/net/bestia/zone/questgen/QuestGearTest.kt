package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import net.bestia.zone.questgen.ending.QuestGear
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuestGearTest {

  private val baseLevels = mapOf(1L to 1, 2L to 20, 3L to 40)
  private val items = mockk<ItemTemplateRegistry> { every { baseLevelOf(any()) } answers { baseLevels[firstArg()] } }
  private val stats = mockk<ItemStatCatalog> {
    every { withRandomStats() } returns baseLevels.keys.toList()
    every { sheetOf(any()) } returns mockk()
  }
  private val roller = mockk<ItemStatRoller> { every { roll(any(), any(), any()) } returns mockk() }

  @Test
  fun `a master gets gear they can use, rolled up to the quest's level`() {
    val gear = QuestGear(items, stats, roller, Random(1))

    val piece = gear.at(level = 25, finer = false)!!

    assertEquals(true, piece.itemId in setOf(1L, 2L))
    verify { roller.roll(any(), 25, 0) }
  }

  @Test
  fun `a finer gift rolls higher and opens sockets more often`() {
    QuestGear(items, stats, roller, Random(1)).at(level = 25, finer = true)

    verify { roller.roll(any(), 35, 15) }
  }

  @Test
  fun `nothing fits a level below every piece`() {
    every { stats.withRandomStats() } returns listOf(3L)

    assertNull(QuestGear(items, stats, roller, Random(1)).at(level = 5, finer = false))
  }
}
