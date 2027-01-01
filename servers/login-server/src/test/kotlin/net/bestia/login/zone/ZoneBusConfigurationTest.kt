package net.bestia.login.zone

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ZoneBusConfigurationTest {

  private val sut = ZoneBusConfiguration(BusConfig(host = "127.0.0.1", port = 1, username = "login", password = "none"))

  /** Making the beans is what the login server's start does with the bus. */
  @Test
  fun `every part of the bus is made while Valkey is down`() {
    val client = sut.busClient()
    val board = sut.nodeBoard(client)
    val parts = listOf(board, sut.worldRebirth(client), sut.gmCommands(client, mockk()), sut.kickOrders(client))

    assertNull(ZoneEndpoints(board).forAccount(1))

    parts.forEach { (it as AutoCloseable).close() }
    client.shutdown()
  }
}
