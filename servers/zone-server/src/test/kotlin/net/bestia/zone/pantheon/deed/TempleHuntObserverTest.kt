package net.bestia.zone.pantheon.deed

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlin.test.Test
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.questgen.QuestgenConfig

class TempleHuntObserverTest {

  private val world = testWorld()
  private val master = world.createEntity { id -> add(id, Master(masterId = MASTER, name = "Ayla")) }

  private val dens = mockk<TempleDens> {
    every { townOf(any()) } returns null
    every { townOf(DEN) } returns HALE
    every { isAtDen(DEN, AT_DEN) } returns true
    every { isAtDen(DEN, AWAY) } returns false
  }
  private val deeds = mockk<TempleDeeds>(relaxed = true)
  private val jobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }

  private val observer = TempleHuntObserver(dens, deeds, jobs, QuestgenConfig(templeHuntKills = 5))

  @Test
  fun `five kills of one pack close to its den are a hunt`() {
    repeat(4) { observer.onKill(world, kill(AT_DEN)) }
    verify(exactly = 0) { deeds.hunted(any(), any(), any()) }

    observer.onKill(world, kill(AT_DEN))

    verify(exactly = 1) { deeds.hunted(MASTER, HALE, DEN) }
  }

  @Test
  fun `kills away from the den or of another pack do not count`() {
    repeat(5) { observer.onKill(world, kill(AWAY)) }
    repeat(5) { observer.onKill(world, kill(AT_DEN, den = OTHER_DEN)) }

    verify(exactly = 0) { deeds.hunted(any(), any(), any()) }
  }

  private fun kill(at: Vec3L, den: Long = DEN): KillFact {
    return KillFact(WOLF, at, setOf(master), level = 10, boss = false, denFeatureId = den)
  }

  private companion object {
    const val MASTER = 80L
    const val HALE = 1
    const val DEN = 10L
    const val OTHER_DEN = 11L
    const val WOLF = 5L
    val AT_DEN = Vec3L(500, 0, 0)
    val AWAY = Vec3L(900, 0, 0)
  }
}
