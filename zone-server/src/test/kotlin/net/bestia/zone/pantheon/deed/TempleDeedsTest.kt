package net.bestia.zone.pantheon.deed

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.bestia.zone.pantheon.TempleRequests
import net.bestia.zone.pantheon.persistence.TempleDeed
import net.bestia.zone.pantheon.persistence.TempleDeedRepository
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.templeNeedPlan

class TempleDeedsTest {

  private val rows = ArrayList<TempleDeed>()
  private val repository = mockk<TempleDeedRepository> {
    every { existsByMasterIdAndQuestIdAndKindAndSubject(any(), any(), any(), any()) } answers {
      rows.any { it.masterId == arg<Long>(0) && it.questId == arg<Long>(1) && it.kind == arg(2) && it.subject == arg<Long>(3) }
    }
    every { save(any()) } answers { firstArg<TempleDeed>().also { rows += it } }
    every { findAllByMasterIdAndQuestIdAndKindAndCountedFalse(any(), any(), any()) } answers {
      rows.filter { it.masterId == arg<Long>(0) && it.questId == arg<Long>(1) && it.kind == arg(2) && !it.counted }
    }
  }
  private val request = StoredQuestPlan(templeNeedPlan(town = HALE, good = 30, amount = 60)).apply { questId = QUEST }
  private val requests = mockk<TempleRequests> {
    every { openOf(any()) } returns null
    every { openOf(HALE) } returns request
    every { countDeed(any(), any(), any(), any()) } answers { arg(3) }
  }

  private val deeds = TempleDeeds(repository, requests, QuestgenConfig(templeHuntUnits = 10))

  @Test
  fun `the priest counts each pack hunted for the request once`() {
    deeds.hunted(MASTER, HALE, DEN)
    deeds.hunted(MASTER, HALE, DEN)
    deeds.hunted(MASTER, HALE, OTHER_DEN)
    assertTrue(deeds.hasHuntsToTell(MASTER, HALE))

    assertEquals(20, deeds.tellHunts(MASTER, MASTER_ENTITY, HALE))

    verify { requests.countDeed(MASTER, MASTER_ENTITY, HALE, 20) }
    assertFalse(deeds.hasHuntsToTell(MASTER, HALE))
  }

  @Test
  fun `a hunt while the temple asks for nothing is no deed`() {
    deeds.hunted(MASTER, DUNMERE, DEN)

    assertEquals(emptyList(), rows)
  }

  private companion object {
    const val QUEST = 70L
    const val MASTER = 80L
    const val MASTER_ENTITY = 800L
    const val HALE = 1
    const val DUNMERE = 2
    const val DEN = 10L
    const val OTHER_DEN = 11L
  }
}
