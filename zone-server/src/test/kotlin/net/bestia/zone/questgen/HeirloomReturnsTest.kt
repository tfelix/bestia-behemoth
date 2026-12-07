package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.ending.HeirloomReturns
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeirloomReturnsTest {

  private val head = TownsfolkIdentity.of(TOWN, 7, 0)
  private val running = StoredQuestPlan(heirloomPlan(TOWN, site = 3, order = 1, head = WorldTarget.townsfolk(head))).apply {
    state = StoredQuestPlan.State.RUNNING
    questId = QUEST
  }
  private val plans = mockk<StoredQuestPlanRepository> {
    every { findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.HEIRLOOM, ActorType.SETTLEMENT, TOWN) } returns listOf(running)
  }
  private val quests = mockk<QuestService> { every { advancePersonal(MASTER, QUEST, BRING_STEP, 1) } returns 1 }
  private val inventory = mockk<InventoryService> {
    every { heldInstance(MASTER, COPY) } returns mockk()
    every { destroyInstance(MASTER, COPY) } returns true
  }
  private val items = mockk<HeirloomItems> {
    every { remainsOf(COPY) } returns (3 to 1)
    every { remainsOf(OTHER_COPY) } returns (3 to 2)
  }
  private val returns = HeirloomReturns(plans, quests, inventory, items)

  @Test
  fun `the family takes it back and the last step counts`() {
    assertNull(returns.handOver(MASTER, COPY, head))

    verify { quests.advancePersonal(MASTER, QUEST, BRING_STEP, 1) }
    verify { inventory.destroyInstance(MASTER, COPY) }
  }

  @Test
  fun `a master who did not find it yet keeps the copy`() {
    every { quests.advancePersonal(MASTER, QUEST, BRING_STEP, 1) } returns 0

    assertEquals(OpError.REQUEST_REFUSED, returns.handOver(MASTER, COPY, head))
    verify(exactly = 0) { inventory.destroyInstance(any(), any()) }
  }

  @Test
  fun `another family's heirloom is not taken`() {
    assertEquals(OpError.REQUEST_REFUSED, returns.handOver(MASTER, OTHER_COPY, head))
    verify(exactly = 0) { inventory.destroyInstance(any(), any()) }
  }

  private companion object {
    const val TOWN = 4
    const val QUEST = 31L
    const val MASTER = 9L
    const val COPY = 500L
    const val OTHER_COPY = 501L
    const val BRING_STEP = 2
  }
}
