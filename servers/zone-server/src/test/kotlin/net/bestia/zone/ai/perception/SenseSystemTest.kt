package net.bestia.zone.ai.perception

import io.mockk.mockk
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.ecs.AiDetail
import net.bestia.zone.ai.ecs.AiThrottle
import net.bestia.zone.ai.ecs.AiThrottleConfig
import net.bestia.zone.ai.ecs.SharedMemoryService
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A creature is looked at only when one of its senses is due, and that must not make any sense miss its turn. */
class SenseSystemTest {

  private class CountingSense(override val name: String, override val intervalSeconds: Float) : Sense {
    override val reads: ComponentClassSet = emptySet()
    override val writes: ComponentClassSet = emptySet()
    var runs = 0

    override fun sense(context: SenseContext) {
      runs++
    }
  }

  private val quick = CountingSense("quick", intervalSeconds = 0.5f)
  private val slow = CountingSense("slow", intervalSeconds = 2f)
  private val everyTick = CountingSense("every tick", intervalSeconds = 0.05f)

  private val agent = AiAgent("test", "test", goals = emptyList(), actionResolver = mockk(), memory = Blackboard())

  @Test
  fun `each sense keeps its own interval`() {
    val world = worldWith(quick, slow)

    repeat(400) { world.tick(TICK) }

    assertEquals(40, quick.runs)
    assertEquals(10, slow.runs)
  }

  @Test
  fun `a sense that is due on every tick runs on every tick`() {
    val world = worldWith(everyTick, slow)

    repeat(100) { world.tick(TICK) }

    assertEquals(100, everyTick.runs)
  }

  @Test
  fun `a creature that comes into sight senses at full rate at once`() {
    agent.detail = AiDetail.BACKGROUND
    val world = worldWith(quick)
    repeat(400) { world.tick(TICK) }
    assertEquals(2, quick.runs, "20 times less often in the background")

    agent.detail = AiDetail.FULL
    repeat(10) { world.tick(TICK) }

    assertTrue(quick.runs >= 3, "it waited for its turn in the background")
  }

  private fun worldWith(vararg senses: Sense) = testWorld(
    systems = listOf(
      SenseSystem(
        senses.toList(), SharedMemoryService(), AiThrottle(AiThrottleConfig(), mockk(), mockk()),
        WorldRulesConfig(tickRate = 20),
      )
    )
  ).also { world ->
    world.createEntity { id ->
      add(id, Position.fromVec3(Vec3L(0, 0, 0)))
      add(id, agent)
    }
  }

  private companion object {
    const val TICK = 0.05f
  }
}
