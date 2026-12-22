package net.bestia.api.auth

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebClientAuthFilterRoutesTest {

  private val map = "/v1/web-client/masters/5/map"

  /** Every path `map_source.gd` asks for; one left out makes the client give up on the whole map with a 401. */
  @Test
  fun `a ticket opens every map path the game client asks for`() {
    val paths = listOf(
      "meta", "find", "regions", "layers/3", "places/7", "places/-9223372036854775808", "t/3/-12/40.png", "h/3/2/12/40.png",
    )

    for (path in paths) {
      assertTrue(WebClientAuthFilter.MAP_ROUTE.matches("$map/$path"), path)
    }
  }

  @Test
  fun `a ticket does not open other routes under the master`() {
    assertFalse(WebClientAuthFilter.MAP_ROUTE.matches("/v1/web-client/masters/5/inventory"))
    assertFalse(WebClientAuthFilter.MAP_ROUTE.matches("$map/x/3/12/40"))
  }
}
