package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.questgen.seed.QuestSeed

class TempleNeedSeedsTest {

  private val stocks = mockk<TempleStocks> {
    every { all() } returns mapOf(LOW to 12, FULL to 70, EMPTY to 0)
    every { goodOf(any()) } returns BREAD
  }
  private val seeds = TempleNeedSeeds(stocks, TempleConfig(stockFull = 80, usedPerDay = 3, asksBelow = 20))

  @Test
  fun `a temple low on its good asks for enough to be full again`() {
    val bySubject = seeds.seeds().associateBy { it.subject }

    assertEquals(setOf(Actor(ActorType.SETTLEMENT, LOW), Actor(ActorType.SETTLEMENT, EMPTY)), bySubject.keys)
    val low = bySubject.getValue(Actor(ActorType.SETTLEMENT, LOW))
    assertEquals(QuestSeed.Kind.TEMPLE_NEED to QuestSeed.Uniqueness.SHARED, low.kind to low.uniqueness)
    assertEquals(QuestSeed.Need(BREAD, 68), low.need)
    assertEquals(QuestSeed.Need(BREAD, 80), bySubject.getValue(Actor(ActorType.SETTLEMENT, EMPTY)).need)
  }

  private companion object {
    const val LOW = 1
    const val FULL = 2
    const val EMPTY = 3
    const val BREAD = 30L
  }
}
