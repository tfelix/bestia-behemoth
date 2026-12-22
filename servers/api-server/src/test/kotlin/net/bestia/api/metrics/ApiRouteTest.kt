package net.bestia.api.metrics

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ApiRouteTest {

  @Test
  fun `a path becomes a route without keeping any id in it`() {
    val routes = mapOf(
      "/v1/web-client/masters/5/map/t/3/1/2.png" to ApiRoute.MAP_TILE,
      "/v1/web-client/masters/5/map/h/1/2/3/-4.png" to ApiRoute.MAP_HABITAT,
      "/v1/web-client/masters/5/map/layers/3" to ApiRoute.MAP_LAYERS,
      "/v1/web-client/masters/5/map/regions" to ApiRoute.MAP_REGIONS,
      "/v1/web-client/masters/5/map/places/-7" to ApiRoute.MAP_PLACE,
      "/v1/web-client/masters/5/map/meta" to ApiRoute.MAP_META,
      "/v1/web-client/emblems/${"ab".repeat(32)}.png" to ApiRoute.EMBLEM,
      "/v1/web-client/texts/${"ab".repeat(16)}/en" to ApiRoute.TEXT,
      "/v1/web-client/masters" to ApiRoute.MASTERS,
      "/v1/web-client/masters/5/inventory" to ApiRoute.MASTERS,
      "/v1/web-client/masters/5/map/../bestias" to ApiRoute.MASTERS,
      "/v1/web-client/masters/5/chat" to ApiRoute.CHAT,
      "/v1/web-client/masters/5/chat/whisper" to ApiRoute.CHAT,
      "/v1/web-client/masters/5/letters" to ApiRoute.LETTERS,
      "/v1/web-client/masters/5/letters/9/read" to ApiRoute.LETTERS,
      "/v1/web-client/masters/5/parcels" to ApiRoute.PARCELS,
      "/v1/web-client/masters/5/parcels/send" to ApiRoute.PARCELS,
      "/v1/web-client/masters/5/auction/act" to ApiRoute.AUCTION,
      "/v1/web-client/masters/5/bestias/7/orders" to ApiRoute.ORDERS,
      "/v1/web-client/masters/5/theodolites" to ApiRoute.SURVEYS,
      "/v1/web-client/masters/5/theodolites/3/survey/stops" to ApiRoute.SURVEYS,
      "/v1/web-client/catalog" to ApiRoute.CATALOG,
      "/v1/web-client/push/subscriptions" to ApiRoute.PUSH,
      "/v1/web-client/gm/accounts/9/ban" to ApiRoute.GM,
      "/v1/web-client/ws" to ApiRoute.WS,
      "/v1/web-client/something-new" to ApiRoute.OTHER,
      "/elsewhere" to ApiRoute.OTHER,
    )

    for ((path, route) in routes) {
      assertEquals(route, ApiRoute.of(path), path)
    }
  }
}
