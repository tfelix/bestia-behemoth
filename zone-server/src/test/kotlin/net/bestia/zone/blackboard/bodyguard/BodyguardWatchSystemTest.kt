package net.bestia.zone.blackboard.bodyguard

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BoardTowns
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Test

class BodyguardWatchSystemTest {

  private val world = testWorld()
  private val issuer = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))) }
  private val guard = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(0, 0, 0))) }

  private val jobs = mockk<OpenBodyguards> {
    every { running() } returns listOf(OpenBodyguards.Job(QUEST, ISSUER, GUARD, destination = TOWN))
  }
  private val commissions = mockk<BodyguardCommissions>(relaxed = true)
  private val masters = mockk<MasterEntityResolver> {
    every { playedMasterEntityOf(ISSUER) } returns issuer
    every { playedMasterEntityOf(GUARD) } returns guard
  }
  private val towns = mockk<BoardTowns> { every { settlementAt(any()) } answers { if (firstArg<Vec3L>().x >= 1_000) TOWN else null } }
  private val executor = mockk<AsyncJobExecutor> { every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() } }

  private val watch = BodyguardWatchSystem(jobs, commissions, masters, towns, executor, BlackboardConfig())

  @Test
  fun `the issuer arriving with its guard close by completes the job`() {
    moveTo(issuer, Vec3L(1_000, 0, 0))
    moveTo(guard, Vec3L(1_030, 0, 0))

    watch.update(world, 1f)

    verify(exactly = 1) { commissions.arrived(QUEST) }
  }

  @Test
  fun `the issuer arriving alone does not complete it`() {
    moveTo(issuer, Vec3L(1_000, 0, 0))

    watch.update(world, 1f)

    verify(exactly = 0) { commissions.arrived(any()) }
  }

  @Test
  fun `the issuer dying on the road fails the job`() {
    world.add(issuer, Dead())

    watch.update(world, 1f)

    verify(exactly = 1) { commissions.issuerDied(QUEST) }
  }

  private fun moveTo(entity: Long, at: Vec3L) {
    world.add(entity, Position.fromVec3(at))
  }

  private companion object {
    const val QUEST = 7L
    const val ISSUER = 10L
    const val GUARD = 11L
    const val TOWN = 3
  }
}
