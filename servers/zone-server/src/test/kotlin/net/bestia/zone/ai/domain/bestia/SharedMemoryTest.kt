package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.ActionResolver
import net.bestia.zone.ai.core.agent.Agent
import net.bestia.zone.ai.core.agent.SimpleAgent
import net.bestia.zone.ai.core.effect.Effects
import net.bestia.zone.ai.core.goal.Goal
import net.bestia.zone.ai.core.goal.priority
import net.bestia.zone.ai.core.planner.PlanExecutor
import net.bestia.zone.ai.core.planner.Planner
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.precondition.Preconditions
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.MemoryScope
import net.bestia.zone.ai.core.state.StateKey
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Proves the three-tier memory model actually shares, in both directions: a team-scoped key cascades
 * from one agent's own action into the shared pack board via [PlanExecutor],
 * and a world-scoped key is visible to any agent at all, even across different packs, once it lands on the
 * single world board.
 */
class SharedMemoryTest {

  private val planner = Planner()
  private val executor = PlanExecutor()

  private val alarmPosition = StateKey<Vec3L>("testAlarmPosition", MemoryScope.TEAM)

  @Test
  fun `what one packmate learns becomes visible to another via the shared team board`() {
    val team = Blackboard()
    val world = Blackboard()
    val spot = Vec3L(2, 0, 0)

    val raiseAlarmGoal = Goal(
      name = "TestRaiseAlarm",
      priority = priority(base = 50f),
      availability = Precondition { true },
      desiredState = listOf(
        Preconditions.satisfies(alarmPosition, "raised the alarm") { it != null },
      ),
    )
    val raiseAlarmAction = Action(
      name = "raiseAlarm",
      effects = listOf(Effects.set(alarmPosition, spot)),
    )
    val scout = SimpleAgent(
      name = "scout",
      goals = listOf(raiseAlarmGoal),
      memory = Blackboard(),
      actionResolver = ActionResolver { listOf(raiseAlarmAction) },
      teamMemory = team,
    )

    val plan = planner.makePlanForAgent(scout, world)
    executor.execute(plan!!, scout, world)

    assertEquals(spot, team.get(alarmPosition))

    val packmate = SimpleAgent(
      name = "packmate",
      goals = emptyList(),
      memory = Blackboard(),
      actionResolver = ActionResolver { emptyList() },
      teamMemory = team,
    )
    assertEquals(spot, packmate.snapshotState(world).get(alarmPosition))
  }

  @Test
  fun `a world-scoped fact one pack learns is visible to an unrelated pack`() {
    val world = Blackboard()
    val rumour = StateKey<String>("rumour", MemoryScope.WORLD)
    val hearRumour = Action(name = "hear", effects = listOf(Effects.set(rumour, "wolves in the pass")))
    val listener = SimpleAgent(
      name = "listener",
      goals = listOf(
        Goal(
          name = "TestHearRumour",
          priority = priority(base = 50f),
          availability = Precondition { true },
          desiredState = listOf(Preconditions.equalTo(rumour, "wolves in the pass")),
        )
      ),
      memory = Blackboard(),
      actionResolver = ActionResolver { listOf(hearRumour) },
      teamMemory = Blackboard(),
    )
    executor.execute(planner.makePlanForAgent(listener, world)!!, listener, world)

    val otherPackAgent = SimpleAgent(
      name = "other-pack",
      goals = emptyList(),
      memory = Blackboard(),
      actionResolver = ActionResolver { emptyList() },
      teamMemory = Blackboard(),
    )

    assertEquals("wolves in the pass", otherPackAgent.snapshotState(world).get(rumour))
  }
}
