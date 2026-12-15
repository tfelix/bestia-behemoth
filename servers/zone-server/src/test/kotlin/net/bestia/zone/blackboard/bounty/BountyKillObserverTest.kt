package net.bestia.zone.blackboard.bounty

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.quest.QuestSigner
import net.bestia.zone.worldboss.FreedWorldBosses
import org.junit.jupiter.api.Test

class BountyKillObserverTest {

  private val world = testWorld()
  private val alice = world.createEntity { id -> add(id, Master(masterId = ALICE, name = "Alice")) }
  private val bob = world.createEntity { id -> add(id, Master(masterId = BOB, name = "Bob")) }
  private val carol = world.createEntity { id -> add(id, Master(masterId = CAROL, name = "Carol")) }
  private val alicesBestia = world.createEntity { id -> add(id, OwnedBestia(ALICE, BLOBBY)) }

  private val signers = setOf(QuestSigner(ALICE), QuestSigner(BOB))
  private val bounties = mockk<OpenBounties> {
    every { ofSpecies(WOLF) } returns listOf(OpenBounties.SpeciesBounty(QUEST, QuestArea.Around(0, 0, 100), signers))
    every { ofSpecies(BEAR) } returns emptyList()
    every { ofLair(any()) } returns emptyList()
    every { ofLair(LAIR) } returns listOf(OpenBounties.LairBounty(LAIR_QUEST, setOf(QuestSigner(ALICE, BLOBBY))))
  }
  private val commissions = mockk<BountyCommissions>(relaxed = true)
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() } }

  private val freedBosses = mockk<FreedWorldBosses> {
    every { boardIdOf(any()) } returns null
    every { boardIdOf(WYRM) } returns FREED_WYRM
  }

  private val observer = BountyKillObserver(bounties, commissions, jobs, freedBosses)

  @Test
  fun `a boss freed from its seal pays the bounty posted under its board id`() {
    every { bounties.ofLair(FREED_WYRM) } returns listOf(OpenBounties.LairBounty(LAIR_QUEST, setOf(QuestSigner(BOB))))
    every { bounties.ofSpecies(WYRM) } returns emptyList()

    observer.onKill(world, KillFact(WYRM, Vec3L(0, 0, 0), setOf(bob), level = 80, boss = true, denFeatureId = null, damageShares = mapOf(bob to 1f)))

    verify { commissions.lairKilled(LAIR_QUEST, mapOf(QuestSigner(BOB) to 1f)) }
  }

  @Test
  fun `the signer who dealt the most damage earns the kill, not a stranger who dealt more`() {
    observer.onKill(world, kill(WOLF, Vec3L(10, 10, 0), mapOf(carol to 0.6f, bob to 0.3f, alice to 0.1f)))

    verify(exactly = 1) { commissions.recordKill(QUEST, QuestSigner(BOB)) }
  }

  @Test
  fun `a bestia that did not sign itself hunts for its master`() {
    observer.onKill(world, kill(WOLF, Vec3L(10, 10, 0), mapOf(alicesBestia to 0.4f, alice to 0.1f, bob to 0.3f)))

    verify(exactly = 1) { commissions.recordKill(QUEST, QuestSigner(ALICE)) }
  }

  @Test
  fun `a kill outside the bounty's area earns nothing`() {
    observer.onKill(world, kill(WOLF, Vec3L(500, 0, 0), mapOf(alice to 1f)))

    verify(exactly = 0) { commissions.recordKill(any(), any()) }
  }

  @Test
  fun `a kill of a species nobody pays for is ignored`() {
    observer.onKill(world, kill(BEAR, Vec3L(0, 0, 0), mapOf(alice to 1f)))

    verify(exactly = 0) { commissions.recordKill(any(), any()) }
  }

  @Test
  fun `a catch ends a bounty target like a kill`() {
    observer.onCaught(world, kill(WOLF, Vec3L(10, 10, 0), mapOf(alice to 0.4f, bob to 0.6f)))

    verify(exactly = 1) { commissions.recordKill(QUEST, QuestSigner(BOB)) }
  }

  @Test
  fun `a bestia that signed a lair bounty itself earns by its own damage`() {
    observer.onKill(world, kill(BEAR, Vec3L(0, 0, 0), mapOf(alicesBestia to 0.25f, carol to 0.75f), den = LAIR))

    verify { commissions.lairKilled(LAIR_QUEST, mapOf(QuestSigner(ALICE, BLOBBY) to 0.25f, QuestSigner(CAROL) to 0.75f)) }
  }

  private fun kill(species: Long, at: Vec3L, shares: Map<Long, Float>, den: Long? = null): KillFact {
    return KillFact(species, at, shares.keys, level = 10, boss = den != null, denFeatureId = den, damageShares = shares)
  }

  private companion object {
    const val WYRM = 70L
    const val FREED_WYRM = -3L
    const val QUEST = 7L
    const val WOLF = 3L
    const val BEAR = 4L
    const val ALICE = 1L
    const val BOB = 2L
    const val CAROL = 5L
    const val BLOBBY = 77L
    const val LAIR = 600L
    const val LAIR_QUEST = 8L
  }
}
