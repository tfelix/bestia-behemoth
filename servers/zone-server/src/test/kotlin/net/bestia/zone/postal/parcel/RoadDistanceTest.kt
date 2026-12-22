package net.bestia.zone.postal.parcel

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.MovementMode
import net.bestia.worldgen.core.NavEdgeKind
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.MacroCourse
import net.bestia.zone.navigation.NavigationService
import net.bestia.zone.navigation.graph.MacroGraphService
import net.bestia.zone.navigation.graph.RuntimeNavEdge
import net.bestia.zone.navigation.graph.RuntimeNavGraph
import net.bestia.zone.postal.office.PostOffices
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoadDistanceTest {

  private var holdsTheWorld = false

  private val world = mockk<WorldView>().also { view ->
    every { view.read(any<World.() -> Any?>()) } answers {
      holdsTheWorld = true
      try {
        firstArg<World.() -> Any?>().invoke(mockk())
      } finally {
        holdsTheWorld = false
      }
    }
  }

  private val offices = mockk<PostOffices> {
    every { doorOf(1) } returns Vec3L(0, 10, 0)
    every { doorOf(2) } returns Vec3L(1000, 10, 0)
    every { doorOf(3) } returns null
  }

  private val road = RuntimeNavEdge(
    a = 0, b = 1, kind = NavEdgeKind.ROAD, modes = setOf(MovementMode.WALK), baseCost = 1000.0,
    lengthMetres = 1000.0, maxAgentHalfWidth = 5.0, waypoints = emptyList(),
  )
  private val roadGraph = RuntimeNavGraph(
    nodePositions = arrayOf(Vec3L(0, 0, 0), Vec3L(1000, 0, 0)),
    nodeKinds = Array(2) { RuntimeNavGraph.NavNodeKindView.SETTLEMENT },
    edges = listOf(road),
    incidentEdges = arrayOf(intArrayOf(0), intArrayOf(0)),
  )

  private val macroGraph = mockk<MacroGraphService>(relaxed = true) {
    every { graph } returns roadGraph
    every { isBlocked(any()) } answers {
      assertTrue(holdsTheWorld, "what is broken belongs to the tick")
      false
    }
  }

  private val navigation = mockk<NavigationService> {
    every { planCourse(any(), any(), any(), any(), any()) } answers {
      assertFalse(holdsTheWorld, "the tick must not wait for the search")
      if (lastArg<(Int) -> Boolean>().invoke(0)) null else MacroCourse(nodes = listOf(1), edges = listOf(0))
    }
  }

  private val roads = RoadDistance(world, offices, navigation, macroGraph)

  @Test
  fun `the way is searched without the world, from what was broken when it was read`() {
    assertEquals(RoadDistance.Road(1.04, listOf(0)), roads.road(1, 2))

    every { macroGraph.isBlocked(0) } returns true
    assertEquals(RoadDistance.Road(2.0, emptyList()), roads.road(1, 2), "round the broken road, over open country")
  }

  @Test
  fun `an office that is gone has no road, and the way to itself needs no search`() {
    assertEquals(null, roads.km(1, 3))
    assertEquals(0.0, roads.km(1, 1))
    verify(exactly = 0) { navigation.planCourse(any(), any(), any(), any(), any()) }
  }
}
