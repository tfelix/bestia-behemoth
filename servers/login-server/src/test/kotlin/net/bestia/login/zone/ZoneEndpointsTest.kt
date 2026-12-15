package net.bestia.login.zone

import net.bestia.bus.NodeBoard
import net.bestia.bus.NodeNotice
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull

class ZoneEndpointsTest {

  private class Board(val posted: List<NodeNotice>, val homes: Map<Long, String> = emptyMap(), val away: Boolean = false) : NodeBoard {
    override fun post(notice: NodeNotice, ttlSeconds: Long) = Unit

    override fun rememberHome(accountIds: Collection<Long>, nodeId: String, ttlSeconds: Long) = Unit

    override fun notices(): List<NodeNotice> {
      check(!away) { "Valkey is away" }
      return posted
    }

    override fun homeOf(accountId: Long): String? {
      return homes[accountId]
    }
  }

  private val full = NodeNotice("zone-1", "one:8090", simulatesWorld = true, players = 90)
  private val empty = NodeNotice("zone-2", "two:8090", simulatesWorld = true, players = 3)
  private val gateway = NodeNotice("zone-3", "three:8090", simulatesWorld = false, players = 0)

  @Test
  fun `an account goes back to the node it last played on`() {
    val endpoints = ZoneEndpoints(Board(listOf(full, empty, gateway), homes = mapOf(ACCOUNT to "zone-1")))

    assertEquals("one:8090", endpoints.forAccount(ACCOUNT))
  }

  @Test
  fun `a new account, or one whose node is gone, goes to the emptiest node that simulates`() {
    val endpoints = ZoneEndpoints(Board(listOf(full, empty, gateway), homes = mapOf(ACCOUNT to "zone-9")))

    assertEquals("two:8090", endpoints.forAccount(ACCOUNT))
    assertEquals("two:8090", endpoints.forAccount(STRANGER))
  }

  @Test
  fun `a node that only passes connections on is used when no other is known`() {
    assertEquals("three:8090", ZoneEndpoints(Board(listOf(gateway))).forAccount(ACCOUNT))
  }

  @Test
  fun `without notices, or without Valkey, the client is left to its own address`() {
    assertNull(ZoneEndpoints(Board(emptyList())).forAccount(ACCOUNT))
    assertNull(ZoneEndpoints(Board(listOf(full), away = true)).forAccount(ACCOUNT))
  }

  private companion object {
    const val ACCOUNT = 7L
    const val STRANGER = 8L
  }
}
