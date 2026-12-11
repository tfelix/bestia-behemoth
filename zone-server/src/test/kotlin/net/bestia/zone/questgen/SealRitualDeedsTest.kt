package net.bestia.zone.questgen

import net.bestia.zone.entity.observe.Deeds
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.questgen.ending.SealRitualDeeds
import net.bestia.zone.questgen.seed.CrackingSealWatch
import org.junit.jupiter.api.Test

class SealRitualDeedsTest {

  private val observer = mockk<DeedObserver>(relaxed = true)
  private val seals = CrackingSealWatch { mapOf(WYRM to Vec3L(1_000, 1_000, 5)) }
  private val deeds = SealRitualDeeds(seals, Deeds(listOf(observer)))
  private val world = testWorld()

  @Test
  fun `who stays to the end of a ritual beside a cracking seal helped bind it`() {
    deeds.onRitualCompleted(world, Vec3L(1_030, 1_010, 5), listOf(MASTER_ENTITY))

    verify { observer.onDeed(world, DeedFact(MASTER_ENTITY, DeedFact.Deed.EXAMINED, WorldTarget.seal(WYRM))) }
  }

  @Test
  fun `a ritual far from any seal binds nothing`() {
    deeds.onRitualCompleted(world, Vec3L(5_000, 1_000, 5), listOf(MASTER_ENTITY))

    verify(exactly = 0) { observer.onDeed(any(), any()) }
  }

  private companion object {
    const val WYRM = 2
    const val MASTER_ENTITY = 11L
  }
}
