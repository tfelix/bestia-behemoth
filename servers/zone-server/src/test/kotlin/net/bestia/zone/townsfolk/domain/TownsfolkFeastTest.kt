package net.bestia.zone.townsfolk.domain

import net.bestia.zone.ai.core.agent.SimpleAgent
import net.bestia.zone.ai.core.planner.Planner
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test
import kotlin.test.assertEquals

/** On a feast day the town downs tools and gathers for the feast hours; on any other day it works. */
class TownsfolkFeastTest {

  private val planner = Planner()
  private val home = Vec3L(100, 100, 0)
  private val post = Vec3L(110, 100, 0)
  private val feast = Vec3L(130, 100, 0)
  private val labourer = Occupation("labourer", "labourer", null, HourWindow(7, 17), HourWindow(22, 6))

  @Test
  fun `on a feast day the labourer leaves the post for the feast`() {
    val plan = planner.makePlanForAgent(agent(hour = 12, feastAt = feast), Blackboard())

    assertEquals("Celebrate", plan?.goal?.name)
    assertEquals(listOf("goToFeast", "celebrate"), plan?.actions?.map { it.name })
  }

  @Test
  fun `on an ordinary day the labourer works`() {
    val plan = planner.makePlanForAgent(agent(hour = 12, feastAt = null), Blackboard())

    assertEquals("WorkShift", plan?.goal?.name)
  }

  @Test
  fun `before the feast hours and once kept, the feast is off the list`() {
    val morning = planner.makePlanForAgent(agent(hour = 8, feastAt = feast), Blackboard())
    assertEquals("WorkShift", morning?.goal?.name)

    val kept = planner.makePlanForAgent(agent(hour = 12, feastAt = feast, celebratedOn = DAY), Blackboard())
    assertEquals("WorkShift", kept?.goal?.name)
  }

  private fun agent(hour: Int, feastAt: Vec3L?, celebratedOn: Long? = null): SimpleAgent {
    val memory = Blackboard().apply {
      set(TownsfolkDomain.POSITION, home, Blackboard.PERMANENT)
      set(TownsfolkDomain.HOME_POSITION, home, Blackboard.PERMANENT)
      set(TownsfolkDomain.WORK_POSITION, post, Blackboard.PERMANENT)
      set(TownsfolkDomain.MINUTE_OF_DAY, hour * HourWindow.MINUTES_PER_HOUR, Blackboard.PERMANENT)
      set(TownsfolkDomain.DAY_INDEX, DAY, Blackboard.PERMANENT)
      set(TownsfolkDomain.WANDER_RADIUS, TownsfolkDomain.DEFAULT_LOITER_RADIUS, Blackboard.PERMANENT)
      set(TownsfolkDomain.TIREDNESS, 20, Blackboard.PERMANENT)
      set(TownsfolkDomain.RESTLESSNESS, 100, Blackboard.PERMANENT)
      set(TownsfolkDomain.OCCUPATION, labourer, Blackboard.PERMANENT)
      feastAt?.let { set(TownsfolkDomain.FEAST_POSITION, it, Blackboard.PERMANENT) }
      celebratedOn?.let { set(TownsfolkDomain.CELEBRATED_ON_DAY, it, Blackboard.PERMANENT) }
    }
    return SimpleAgent(
      name = "labourer",
      goals = TownsfolkDomain.Goals.ALL,
      memory = memory,
      actionResolver = TownsfolkDomainFixture.resolver(),
    )
  }

  private companion object {
    const val DAY = 42L
  }
}
