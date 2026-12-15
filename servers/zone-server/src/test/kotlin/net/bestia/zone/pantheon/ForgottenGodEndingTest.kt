package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.seed.QuestSeed
import java.util.Optional
import kotlin.test.Test

class ForgottenGodEndingTest {

  private val quests = mockk<QuestService> { every { contributionsOf(QUEST) } returns mapOf(1L to 5, 2L to 40, 3L to 12, 4L to 12) }
  private val secondPatrons = mockk<SecondPatrons>(relaxed = true)
  private val chronicle = mockk<LivingChronicle>(relaxed = true)
  private val masters = mockk<MasterRepository> {
    every { findById(any()) } answers { Optional.of(mockk<Master> { every { name } returns "Master ${firstArg<Long>()}" }) }
  }
  private val ending = ForgottenGodEnding(quests, secondPatrons, chronicle, masters)

  private val seed = QuestSeed(
    QuestSeed.Kind.FORGOTTEN_GOD, GOD, listOf(Actor(ActorType.SITE, 8), Actor(ActorType.SETTLEMENT, TOWN), Actor(ActorType.SETTLEMENT, 7)),
    QuestSeed.Uniqueness.SHARED,
  )

  @Test
  fun `the asking town takes the god in, and the history names the three who did most`() {
    ending.remember(seed, QUEST)

    verify { secondPatrons.record(TOWN, GOD.index) }
    for ((masterId, name) in listOf(2L to "Master 2", 3L to "Master 3", 4L to "Master 4")) {
      verify { chronicle.record(EventKind.GOD_REMEMBERED, listOf(GOD, Actor(ActorType.SETTLEMENT, TOWN)), null, LivingChronicle.Doer(masterId, name)) }
    }
    verify(exactly = 3) { chronicle.record(any(), any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 70L
    const val TOWN = 6
    val GOD = Actor(ActorType.DEITY, 2)
  }
}
