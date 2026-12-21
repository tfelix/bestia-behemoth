package net.bestia.zone.cluster.harness

import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusRequest
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.webclient.RoutedRequests
import net.bestia.zone.webclient.WebClientRequestDispatcher
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The api-server asks the west node about an account whose master the east node simulates. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderRequestTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    player.putAcrossTheBorder(player.masterEntityId())
    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.EAST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `the question is answered by the node that simulates the master`() {
    val request = BusRequest("border-1", "nobody", System.currentTimeMillis() + 5_000, player.accountId, null, ZoneQuery.ListMasters)

    val westAlone = world.west.bean<WebClientRequestDispatcher>().handle(request)
    val routed = world.west.bean<RoutedRequests>().handle(request)

    assertFalse(inWorld(westAlone), "the west node alone does not know the master is played")
    assertEquals(BusReply.Status.OK, routed.status)
    assertTrue(inWorld(routed))
  }

  private fun inWorld(reply: BusReply): Boolean {
    return (reply.answer as ZoneAnswer.Masters).masters.any { it.inWorld }
  }
}
