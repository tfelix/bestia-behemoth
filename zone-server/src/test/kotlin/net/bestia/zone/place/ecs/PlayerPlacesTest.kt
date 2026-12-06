package net.bestia.zone.place.ecs

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PlayerPlacesTest {

  private val names = mockk<PlaceNameService> {
    every { resolve(any(), any()) } returns PlaceRef("Elm Vale")
  }

  @Test
  fun `a place on a guild's Stronghold grounds names that guild`() {
    val places = PlayerPlaces(names) { x, _ -> if (x < 100) 42L else null }

    assertEquals(PlaceRef("Elm Vale", strongholdGuildId = 42L), places.at(10, 10))
  }

  @Test
  fun `a place off any grounds names no guild`() {
    val places = PlayerPlaces(names) { _, _ -> null }

    assertEquals(PlaceRef("Elm Vale"), places.at(500, 10))
  }
}
