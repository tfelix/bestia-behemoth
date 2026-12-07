package net.bestia.zone.worldboss

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Test

class WorldBossFatesTest {

  private val monsters = mockk<WorldBossMonsters> {
    every { monsterOf(any()) } returns null
    every { monsterOf(WYRM_SPECIES) } returns WYRM
  }
  private val chronicle = mockk<LivingChronicle>(relaxed = true)

  // Runs each job at once, so the test sees what it wrote.
  private val jobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }
  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Master(masterId = 9, name = "Ayla")) }
  private val masters = mockk<MasterEntityResolver> { every { masterEntityOf(any(), master) } returns master }
  private val fates = WorldBossFates(monsters, chronicle, jobs, mockk(), masters)

  @Test
  fun `a boss killed in its lair is slain by the master who did most of it`() {
    fates.defeated(world, WYRM_SPECIES, by = master, caught = false)

    verify { chronicle.record(EventKind.MONSTER_SLAIN, listOf(WYRM_ACTOR), null, LivingChronicle.Doer(9, "Ayla")) }
  }

  @Test
  fun `a boss in a trap is caught, not slain`() {
    fates.defeated(world, WYRM_SPECIES, by = master, caught = true)

    verify { chronicle.record(EventKind.MONSTER_CAUGHT, listOf(WYRM_ACTOR), null, LivingChronicle.Doer(9, "Ayla")) }
  }

  @Test
  fun `a broken seal frees the boss, and a ritual seals it again`() {
    fates.freed(WYRM_SPECIES)
    fates.resealed(WYRM_SPECIES)

    verify { chronicle.record(EventKind.MONSTER_AWOKE, listOf(WYRM_ACTOR), null, null) }
    verify { chronicle.record(EventKind.MONSTER_SEALED, listOf(WYRM_ACTOR), null, null) }
  }

  @Test
  fun `a species that is no world boss of this world leaves the history alone`() {
    fates.freed(OTHER_SPECIES)

    verify(exactly = 0) { chronicle.record(any(), any(), any(), any()) }
  }

  private companion object {
    const val WYRM_SPECIES = 70L
    const val OTHER_SPECIES = 71L
    const val WYRM = 2
    val WYRM_ACTOR = Actor(ActorType.MONSTER, WYRM)
  }
}
