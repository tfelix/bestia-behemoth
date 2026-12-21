package net.bestia.zone.cluster.harness

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test

/** Both nodes hold every marker of the world map, and agree on its revision. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderMarkersTest {

  private lateinit var world: SplitWorld

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    val player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `a marker of one node is on the other, and goes there when it goes here`() {
    val marker = MapMarker("border-test:1", MapMarkerStyle.WAR_ZONE, MapShape.Circle(0.0, 0.0, 10.0))

    world.west.bean<MapMarkers>().replaceLayer("border-test", listOf(marker))
    await().atMost(WAIT).until { marker in world.east.bean<MapMarkers>().snapshot().markers }

    world.west.bean<MapMarkers>().replaceLayer("border-test", emptyList())
    await().atMost(WAIT).until { marker !in world.east.bean<MapMarkers>().snapshot().markers }
  }

  @Test
  fun `one node counts the revision and the other follows it`() {
    val marker = MapMarker("border-count:1", MapMarkerStyle.WAR_ZONE, MapShape.Circle(0.0, 0.0, 10.0))
    world.east.bean<MapMarkers>().replaceLayer("border-count", listOf(marker))

    // The lease is taken with the node's heartbeat, and the markers are told again every half minute.
    await().atMost(LEASE_WAIT).until {
      val west = world.west.bean<MapMarkers>().snapshot()
      val east = world.east.bean<MapMarkers>().snapshot()
      west.revision > 0 && west.revision == east.revision && marker in west.markers
    }
  }

  private companion object {
    val LEASE_WAIT: java.time.Duration = java.time.Duration.ofSeconds(90)
  }
}
