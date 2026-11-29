package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestView
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TempleDeliveriesTest {

  private var status = QuestStatus.OPEN
  private val stone = objective(itemId = 10L, required = 200, progress = 180)
  private val plank = objective(itemId = 11L, required = 120, progress = 120)
  private val quests = mockk<QuestService>(relaxed = true) {
    every { viewFor(5L, 77L) } answers { viewWith(status) }
    every { advanceShared(77L, any(), any(), 5L) } answers { thirdArg() }
  }
  private val inventory = mockk<InventoryService> { every { consumeAll(any(), any()) } returns true }
  private val sut = TempleDeliveries(quests, inventory)

  @Test
  fun `a member hands over what the phase still wants and no more`() {
    val delivery = sut.deliver(5L, 77L, mapOf(10L to 50, 11L to 30))

    assertEquals(mapOf(10L to 20), delivery?.given)
    verify { inventory.consumeAll(5L, listOf(10L to 20)) }
    verify(exactly = 0) { inventory.consumeAll(5L, listOf(11L to 30)) }
  }

  @Test
  fun `the hand-over that completes the quest completes the phase`() {
    every { quests.advanceShared(77L, 0, 20, 5L) } answers { status = QuestStatus.COMPLETED; 20 }

    assertEquals(true, sut.deliver(5L, 77L, mapOf(10L to 50))?.phaseComplete)
  }

  @Test
  fun `nothing the phase wants, nothing handed over`() {
    assertNull(sut.deliver(5L, 77L, mapOf(11L to 30)))
  }

  private fun viewWith(questStatus: QuestStatus): QuestView {
    return mockk {
      every { objectives } returns listOf(stone, plank)
      every { status } returns questStatus
    }
  }

  private fun objective(itemId: Long, required: Int, progress: Int): QuestView.Objective {
    return QuestView.Objective(ObjectiveKind.BRING, ObjectiveScope.SHARED, itemId, null, null, required, progress, yours = 0)
  }
}
