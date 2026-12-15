package net.bestia.zone.workexp

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.config.WorkExpConfig
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.getOrThrow
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TravelExpSystemTest {

  private val world: EcsWorld = testWorld()
  private val worldService = mockk<WorldService> {
    every { config } returns mockk { every { voxelSize } returns 1.0 }
  }
  private val sut = TravelExpSystem(
    WorkExpConfig(), ExpPayout(MasterEntityResolver(mockk(relaxed = true))), worldService,
  )

  private fun walker(): EntityId = world.createEntity { id ->
    add(id, Master(masterId = 1L, name = "Ayla"))
    add(id, Position.fromVec3(Vec3L(0, 0, 0)))
  }

  /** Walks [metres] east in beats of [step] metres, one beat at a time. */
  private fun walk(id: EntityId, metres: Long, step: Long = 50) {
    val position = world.getOrThrow<Position>(id)
    var left = metres
    while (left > 0) {
      val leg = minOf(step, left)
      position.x += leg
      left -= leg
      sut.update(world, BEAT)
    }
  }

  @Test
  fun `a kilometre walked pays three EXP`() {
    val id = walker()
    sut.update(world, BEAT)

    walk(id, 1000)

    assertEquals(3, world.get(id, GainExp::class)?.value)
  }

  @Test
  fun `less than a third of a kilometre pays nothing yet, but counts`() {
    val id = walker()
    sut.update(world, BEAT)

    walk(id, 300)
    assertNull(world.get(id, GainExp::class))

    walk(id, 40)
    assertEquals(1, world.get(id, GainExp::class)?.value)
  }

  @Test
  fun `a teleport is not travel`() {
    val id = walker()
    sut.update(world, BEAT)

    world.getOrThrow<Position>(id).x += 5_000
    sut.update(world, BEAT)

    assertNull(world.get(id, GainExp::class))
  }

  private companion object {
    const val BEAT = 5f
  }
}
