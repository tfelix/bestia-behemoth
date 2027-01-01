package net.bestia.zone.ai.ecs

import io.mockk.mockk
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An agent is visited on a tick exactly when one of the stages has something to do for it. */
class AiTurnsTest {

  private val world = testWorld()
  private val sut = AiTurns()

  @Test
  fun `only the agents with a stage due are visited`() {
    val due = agentDueAt(0L)
    agentDueAt(5L)

    sut.gather(world)

    assertEquals(listOf(due), visited())
  }

  @Test
  fun `each stage alone makes an agent due`() {
    val stages = listOf<(AiAgent) -> Unit>(
      { it.nextDetailTick = 0L },
      { it.nextPerceptionTick = 0L },
      { it.nextSenseTick = 0L },
      { it.nextThinkTick = 0L },
      { it.nextActTick = 0L },
    )
    val due = stages.map { makeDue -> agentDueAt(5L, makeDue) }

    sut.gather(world)

    assertEquals(due, visited())
  }

  @Test
  fun `an agent that leaves the world during the tick is skipped`() {
    val stays = agentDueAt(0L)
    val leaves = agentDueAt(0L)
    sut.gather(world)

    world.destroy(leaves)

    assertEquals(listOf(stays), visited())
  }

  @Test
  fun `a list gathered on another tick is not used`() {
    val agents = listOf(agentDueAt(0L), agentDueAt(5L))
    sut.gather(world)

    world.tick(0.05f)

    assertEquals(agents, visited())
  }

  @Test
  fun `a creature that comes into sight is due to look around at once`() {
    val agent = agentWithTicks(5L)

    agent.detail = AiDetail.BACKGROUND

    assertTrue(agent.nextTurnTick <= 0L)
  }

  private fun visited(): List<EntityId> {
    return sut.query(world).map { it }
  }

  private fun agentDueAt(tick: Long, change: (AiAgent) -> Unit = {}): EntityId {
    return world.createEntity { id -> add(id, agentWithTicks(tick).also(change)) }
  }

  private fun agentWithTicks(tick: Long): AiAgent {
    return AiAgent("test", "test", goals = emptyList(), actionResolver = mockk(), memory = Blackboard()).apply {
      nextDetailTick = tick
      nextPerceptionTick = tick
      nextSenseTick = tick
      nextThinkTick = tick
      nextActTick = tick
    }
  }
}
