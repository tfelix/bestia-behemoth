package net.bestia.zone.cluster.harness

import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.session.ConnectionInfoService
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertTrue

/** The east node knows a player of the west node that stands far from the border, and can write to it. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class PlayersOfOtherNodesTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `the east node hears which master the account plays in the west`() {
    val master = world.west.bean<ConnectionInfoService>().activeMasterIdOf(player.accountId)!!

    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
    assertTrue(world.east.bean<ConnectionInfoService>().isPlayingAnywhere(player.accountId, master))
  }

  @Test
  @Order(2)
  fun `a message the east node writes to that player reaches its client`() {
    world.east.bean<OutMessageProcessor>().sendToPlayer(player.accountId, ChatSMSG(ChatType.BROADCAST, TEXT))

    await().atMost(WAIT).until { player.shown.any { it.hasChatSmsg() && it.chatSmsg.text == TEXT } }
  }

  @Test
  @Order(3)
  fun `the west node forgets the players of an east node that stopped`() {
    val seller = PlayerAtTheBorder(world, isSecond = true)
    seller.putAcrossTheBorder(seller.masterEntityId())
    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(seller.accountId) == SplitWorld.EAST_NODE_ID }

    world.stopEast()

    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(seller.accountId) == null }
  }

  private companion object {
    const val TEXT = "written on the east node"
  }
}
