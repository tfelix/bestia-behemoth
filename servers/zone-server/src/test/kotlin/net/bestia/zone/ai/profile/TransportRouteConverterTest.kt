package net.bestia.zone.ai.profile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TransportRouteConverterTest {

  private val converter = TransportRouteConverter()

  @Test
  fun `a route survives its column`() {
    val routes = listOf(
      TransportRoute(1, 2, carry = listOf(59, 60), keepItemId = 46, keepAmount = 10, leaveWhen = TransportRoute.LeaveWhen.ANY),
      TransportRoute(fromPlaceId = 1, toGuildStorage = true),
    )

    routes.forEach { assertEquals(it, converter.convertToEntityAttribute(converter.convertToDatabaseColumn(it))) }
  }

  @Test
  fun `no route is no column`() {
    assertNull(converter.convertToDatabaseColumn(TransportRoute()))
    assertEquals(TransportRoute(), converter.convertToEntityAttribute(null))
  }
}
