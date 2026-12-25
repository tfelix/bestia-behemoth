package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Whom an area skill finds where many entities stand close together. */
class CrowdReachTest {

  private val world = testWorld()
  private val index = EntityAOIService()
  private val services = mockk<SkillWorldServices>(relaxed = true) {
    every { aoi } returns index
  }
  private val sut = BudgetedSkillWorld(
    world, SkillBudget(maxOps = 64, maxQueryResults = 2, maxMillis = 250L), services, casterId = 1L, skillId = 1L, skillLevel = 1
  )

  @Test
  fun `a crowd over the limit is reached from the nearest body on, instead of not at all`() {
    val far = body(Vec3L(3, 0, 0))
    val near = body(Vec3L(1, 0, 0))
    val middle = body(Vec3L(2, 0, 0))

    val reached = sut.livingInCube(CENTRE, EDGE)

    assertEquals(listOf(near, middle), reached, "$far is the one too many")
  }

  @Test
  fun `loot, trees and the dead take no place`() {
    at(Vec3L(0, 0, 0))
    at(Vec3L(0, 0, 0))
    body(Vec3L(1, 0, 0)).also { world.add(it, Dead()) }
    val living = body(Vec3L(3, 0, 0))

    assertEquals(listOf(living), sut.livingInCube(CENTRE, EDGE))
  }

  private fun body(at: Vec3L): EntityId {
    return at(at).also { world.add(it, Health(100, 100)) }
  }

  private fun at(at: Vec3L): EntityId {
    val id = world.createEntity { add(it, Position.fromVec3(at)) }
    index.setEntityPosition(id, at)

    return id
  }

  private companion object {
    val CENTRE = Vec3L(0, 0, 0)
    const val EDGE = 10L
  }
}
