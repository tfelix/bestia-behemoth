package net.bestia.bus

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NodeChoiceTest {

  private class Board(var up: List<String>, val homes: Map<Long, String> = emptyMap(), var broken: Boolean = false) : NodeBoard {
    var reads = 0

    override fun post(notice: NodeNotice, ttlSeconds: Long) {}

    override fun rememberHome(accountIds: Collection<Long>, nodeId: String, ttlSeconds: Long) {}

    override fun notices(): List<NodeNotice> {
      reads++
      check(!broken) { "the board is down" }
      return up.map { NodeNotice(it, publicEndpoint = "", simulatesWorld = true, players = 0) }
    }

    override fun homeOf(accountId: Long): String? {
      return homes[accountId]
    }
  }

  @Test
  fun `the node an account last played on is asked while it is up`() {
    val choice = NodeChoice(Board(listOf("a", "b"), homes = mapOf(7L to "b")), defaultNode = "a")

    assertEquals("b", choice.nodeFor(7))
    assertEquals("a", choice.nodeFor(8))
  }

  @Test
  fun `a node that is up is asked when the home and the configured node are down`() {
    val choice = NodeChoice(Board(listOf("c"), homes = mapOf(7L to "b")), defaultNode = "a")

    assertEquals("c", choice.nodeFor(7))
    assertEquals("c", choice.nodeFor(0))
  }

  @Test
  fun `the configured node is asked when the board is empty or cannot be read`() {
    assertEquals("a", NodeChoice(Board(emptyList()), defaultNode = "a").nodeFor(7))
    assertEquals("a", NodeChoice(Board(listOf("b"), broken = true), defaultNode = "a").nodeFor(7))
  }

  @Test
  fun `another node is offered for a second try, and none when there is only one`() {
    assertEquals("b", NodeChoice(Board(listOf("a", "b")), defaultNode = "a").another("a"))
    assertNull(NodeChoice(Board(listOf("a")), defaultNode = "a").another("a"))
  }

  @Test
  fun `the board is read once for many questions in a short time`() {
    var now = 1_000L
    val board = Board(listOf("a"))
    val choice = NodeChoice(board, defaultNode = "a") { now }

    repeat(10) { choice.nodeFor(0) }
    assertEquals(1, board.reads)

    now += 6_000
    choice.nodeFor(0)
    assertEquals(2, board.reads)
  }
}
