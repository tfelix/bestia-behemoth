package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.ending.QuestReturns
import net.bestia.zone.questgen.ending.QuestRewards
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.reliquary.Reliquaries
import net.bestia.zone.treasure.Relics
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuestReturnsTest {

  private val stored = StoredQuestPlan(lostRelicPlan(BLADE, WorldTarget.townsfolk(1), home = HOME)).apply {
    state = StoredQuestPlan.State.RUNNING
    questId = QUEST
  }
  private val plans = mockk<StoredQuestPlanRepository> {
    every { findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.LOST_RELIC, ActorType.ARTIFACT, BLADE) } returns listOf(stored)
  }
  private val quests = mockk<QuestService> {
    every { advancePersonal(any(), any(), any(), any()) } returns 0
    every { advancePersonal(AYLA.masterId, QUEST, BRING_STEP, 1) } returns 1
  }
  private val inventory = mockk<InventoryService> {
    every { heldInstance(any(), any()) } returns mockk()
  }
  private val relics = mockk<Relics>(relaxed = true) {
    every { artifactOf(any()) } returns null
    every { artifactOf(COPY) } returns BLADE
    every { homeOf(BLADE) } returns HOME
  }
  private val chronicle = mockk<LivingChronicle>(relaxed = true)
  private val rewards = mockk<QuestRewards>(relaxed = true)
  private val reliquaries = mockk<Reliquaries> { every { keep(any(), any(), any()) } returns true }

  private val returns = QuestReturns(plans, quests, inventory, relics, chronicle, rewards, reliquaries)

  @Test
  fun `the winner on the way home finishes the quest, and its ending pays`() {
    assertNull(returns.handOver(AYLA, COPY, HOME))

    verify { quests.advancePersonal(AYLA.masterId, QUEST, BRING_STEP, 1) }
    verify { reliquaries.keep(AYLA.masterId, COPY, HOME) }
    val actors = listOf(Actor(ActorType.ARTIFACT, BLADE), Actor(ActorType.SETTLEMENT, HOME))
    verify { chronicle.record(EventKind.ARTIFACT_ENSHRINED, actors, null, AYLA) }
    verify(exactly = 0) { rewards.payReturn(any(), any()) }
  }

  @Test
  fun `anybody else who carries it home is paid by the town at once`() {
    assertNull(returns.handOver(BRANN, COPY, HOME))

    verify { reliquaries.keep(BRANN.masterId, COPY, HOME) }
    verify { rewards.payReturn(BRANN.masterId, HOME) }
  }

  @Test
  fun `another relic, or the wrong town, takes nothing`() {
    assertEquals(OpError.REQUEST_REFUSED, returns.handOver(AYLA, relicCopy = 78, HOME))
    assertEquals(OpError.REQUEST_REFUSED, returns.handOver(AYLA, COPY, town = HOME + 1))

    verify(exactly = 0) { reliquaries.keep(any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 40L
    const val BLADE = 3
    const val HOME = 6
    const val COPY = 77L

    /** The fixture's bring step is its fourth objective. */
    const val BRING_STEP = 3
    val AYLA = LivingChronicle.Doer(9, "Ayla")
    val BRANN = LivingChronicle.Doer(10, "Brann")
  }
}
