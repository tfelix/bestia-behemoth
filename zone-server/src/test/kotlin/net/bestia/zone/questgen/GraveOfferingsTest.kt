package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.ending.GraveOfferings
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ayla lets the oath for Bram go; Varn, who slew him, lies in grave 6. */
class GraveOfferingsTest {

  private val running = StoredQuestPlan(vengeancePlan(avenger = 4, slain = BRAM, slayer = VARN)).apply {
    state = StoredQuestPlan.State.RUNNING
    questId = QUEST
  }
  private val plans = mockk<StoredQuestPlanRepository> { every { findAllByState(StoredQuestPlan.State.RUNNING) } returns listOf(running) }
  private val quests = mockk<QuestService> { every { advancePersonal(AYLA, QUEST, any(), 1) } returns 1 }
  private var bread = 2
  private val inventory = mockk<InventoryService> {
    every { freeAmount(AYLA, null, BREAD_ID) } answers { bread }
    every { consumeAll(AYLA, listOf(BREAD_ID to 1)) } returns true
  }
  private val offerings = GraveOfferings(plans, quests, inventory)

  @Test
  fun `bread laid on the slayer's grave counts for that grave's step`() {
    assertTrue(offerings.lay(AYLA, WorldTarget.grave(VARN)))

    verify { quests.advancePersonal(AYLA, QUEST, SLAYER_OFFERING_STEP, 1) }
    verify { inventory.consumeAll(AYLA, listOf(BREAD_ID to 1)) }
  }

  @Test
  fun `without bread, or at a grave the quest does not lead to now, nothing is laid`() {
    every { quests.advancePersonal(AYLA, QUEST, any(), 1) } returns 0
    assertFalse(offerings.lay(AYLA, WorldTarget.grave(VARN)))

    bread = 0
    assertFalse(offerings.lay(AYLA, WorldTarget.grave(BRAM)))
    assertFalse(offerings.lay(AYLA, WorldTarget.grave(99)))
    verify(exactly = 0) { inventory.consumeAll(any(), any()) }
  }

  private companion object {
    const val QUEST = 7L
    const val AYLA = 9L
    const val BRAM = 5
    const val VARN = 6
    const val SLAYER_OFFERING_STEP = 4
  }
}
