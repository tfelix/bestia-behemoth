package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.ThreadKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.chronicle.LivingThread
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.ThreadSeeds
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ThreadSeedsTest {

  private val chronicle = mockk<LivingChronicle>()

  @Test
  fun `a lost artifact, a boss at large, an open oath, a house without heir and a hunted cult are seeds for a race, other open stories are not seeds yet`() {
    val blade = Actor(ActorType.ARTIFACT, 3)
    val battlefield = Actor(ActorType.SITE, 8)
    val lair = Actor(ActorType.SITE, 9)
    val avenger = Actor(ActorType.FIGURE, 4)
    val slain = Actor(ActorType.FIGURE, 5)
    val lastRuler = Actor(ActorType.FIGURE, 6)
    val people = Actor(ActorType.CIV, 1)
    val cult = Actor(ActorType.CULT, 2)
    every { chronicle.openThreads() } returns listOf(
      LivingThread(ThreadKind.ARTIFACT_LOST, listOf(blade, battlefield), sinceEvent = 30),
      LivingThread(ThreadKind.ARTIFACT_AWAY, listOf(blade, Actor(ActorType.SETTLEMENT, 0)), sinceEvent = 30),
      LivingThread(ThreadKind.BOSS_SEALED, listOf(Actor(ActorType.MONSTER, 1)), sinceEvent = 12),
      LivingThread(ThreadKind.BOSS_AT_LARGE, listOf(Actor(ActorType.MONSTER, 2), lair), sinceEvent = 14),
      LivingThread(ThreadKind.VENGEANCE_UNFULFILLED, listOf(avenger, slain), sinceEvent = 40),
      LivingThread(ThreadKind.HOUSE_WITHOUT_HEIR, listOf(lastRuler, people), sinceEvent = 50),
      LivingThread(ThreadKind.CULT_PERSECUTED, listOf(cult, people), sinceEvent = 60),
    )

    val seeds = ThreadSeeds(chronicle).seeds()

    assertEquals(
      listOf(
        QuestSeed(QuestSeed.Kind.LOST_RELIC, blade, listOf(battlefield), QuestSeed.Uniqueness.UNIQUE),
        QuestSeed(QuestSeed.Kind.SLAY_BOSS, Actor(ActorType.MONSTER, 2), listOf(lair), QuestSeed.Uniqueness.UNIQUE),
        QuestSeed(QuestSeed.Kind.VENGEANCE, avenger, listOf(slain), QuestSeed.Uniqueness.UNIQUE),
        QuestSeed(QuestSeed.Kind.HOUSE_CLAIM, lastRuler, listOf(people), QuestSeed.Uniqueness.UNIQUE),
        QuestSeed(QuestSeed.Kind.CULT, cult, listOf(people), QuestSeed.Uniqueness.UNIQUE),
      ),
      seeds,
    )
  }
}
