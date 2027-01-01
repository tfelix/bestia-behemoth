package net.bestia.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisURI
import net.bestia.api.push.PushSubscriptionRepository
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusRequest
import net.bestia.bus.contract.LastWorld
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.MapPoint
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import net.bestia.bus.valkey.ValkeyAppPresence
import net.bestia.bus.valkey.ValkeyEventPublisher
import net.bestia.bus.valkey.ValkeyRequestServer
import net.bestia.bus.valkey.ValkeyWorldRebirth
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeout
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.client.standard.StandardWebSocketClient
import org.springframework.web.socket.handler.TextWebSocketHandler
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Date
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The api-server end to end against a stand-in zone: a request server on the real bus whose answers each test
 * sets, and an event publisher with the zone's own Valkey user.
 */
class ApiServerScenarioTest : ApiScenarioTestBase() {

  @Autowired
  private lateinit var rest: TestRestTemplate

  @Autowired
  private lateinit var push: RecordingPush

  @Autowired
  private lateinit var subscriptions: PushSubscriptionRepository

  @LocalServerPort
  private var port: Int = 0

  private val mapper = jacksonObjectMapper()
  private lateinit var zoneClient: RedisClient
  private lateinit var zone: ValkeyRequestServer
  private lateinit var events: ValkeyEventPublisher

  @Volatile
  private var answer: (BusRequest) -> BusReply = { BusReply.of(it.correlationId, BusReply.Status.NOT_FOUND) }
  private val asked = CopyOnWriteArrayList<BusRequest>()

  @BeforeAll
  fun startZone() {
    val uri = RedisURI.Builder.redis(ApiTestContainers.valkey.host, ApiTestContainers.valkey.getMappedPort(6379))
      .withAuthentication("zone", "zone-dev-password".toCharArray())
      .build()
    zoneClient = RedisClient.create(uri)
    zone = ValkeyRequestServer(zoneClient, "zone-1", { request -> asked += request; answer(request) })
    events = ValkeyEventPublisher(zoneClient)
  }

  @AfterAll
  fun stopZone() {
    events.close()
    zone.close()
    zoneClient.shutdown()
  }

  @BeforeEach
  fun reset() {
    asked.clear()
    push.sent.clear()
    answer = { BusReply.of(it.correlationId, BusReply.Status.NOT_FOUND) }
  }

  @Test
  fun `a call without a web client token is refused`() {
    assertEquals(401, rest.getForEntity("/v1/web-client/masters", String::class.java).statusCode.value())
    assertEquals(401, get("/v1/web-client/masters", token = "not-a-token").statusCode.value())
  }

  @Test
  fun `the account's masters come from the zone, asked on its behalf`() {
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.Masters(listOf(ZoneAnswer.Masters.Master(5, 1, "Ayla", 12, "Ashfen", false)))) }

    val body = json(get("/v1/web-client/masters", accountId = 41))

    assertEquals("Ayla", body[0]["name"].asText())
    assertEquals(41L, asked.single().accountId)
  }

  @Test
  fun `during a rebirth the world answers from the bus alone, and keeps naming the last world after it`() {
    val rebirth = ValkeyWorldRebirth(zoneClient)
    rebirth.begin(LastWorld("Genesis", "VOID_TEAR", "LOST", 300, 100, 2, 1_800_000_000_000))
    try {
      val reborn = json(get("/v1/web-client/world", accountId = 43))

      assertTrue(reborn["rebirth"].asBoolean())
      assertTrue(reborn["current"].isNull)
      assertEquals("VOID_TEAR", reborn["last"]["threat"].asText())
      assertTrue(asked.isEmpty())
    } finally {
      rebirth.end()
      rebirth.close()
    }

    answer = { BusReply.ok(it.correlationId, ZoneAnswer.WorldData("Arvel", 12, null, null)) }
    val living = json(get("/v1/web-client/world", accountId = 43))

    assertFalse(living["rebirth"].asBoolean())
    assertEquals("Arvel", living["current"]["name"].asText())
    assertEquals("Genesis", living["last"]["name"].asText())
  }

  @Test
  fun `a master's recap carries what is told of the ended world`() {
    val told = ZoneAnswer.Fact("MOST_KILLS", listOf("Ayla"), amount = 312)
    answer = {
      BusReply.ok(it.correlationId, ZoneAnswer.Recap("Genesis", ZoneAnswer.GameDay(3, 2, 5), false, "Ayla", listOf(told), emptyList()))
    }

    val body = json(get("/v1/web-client/masters/5/recap", accountId = 44))

    assertEquals("Genesis", body["worldName"].asText())
    assertEquals(312, body["world"][0]["amount"].asInt())
    assertEquals(ZoneQuery.Recap(5), asked.single().query)
  }

  @Test
  fun `the Covenant Watch shows the zone's bars`() {
    answer = {
      val bars = listOf(ZoneAnswer.CovenantBar("CHAOS", 18, 40, "MISSED", 4), ZoneAnswer.CovenantBar("ETERNITY", 52, 44, "EXCEEDED", 9))
      BusReply.ok(it.correlationId, ZoneAnswer.CovenantData(5, false, bars, "ETERNITY", listOf("ETERNITY")))
    }

    val watch = json(get("/v1/web-client/covenant", accountId = 43))

    assertEquals(5, watch["week"].asInt())
    assertEquals("ETERNITY", watch["circleOpposes"].asText())
    assertEquals(listOf(18L, 52L), watch["bars"].map { it["score"].asLong() })
    assertEquals(ZoneQuery.Covenant, asked.last().query)
  }

  @Test
  fun `the zone's refusals become HTTP statuses`() {
    answer = { BusReply.of(it.correlationId, BusReply.Status.NOT_FOUND) }
    assertEquals(404, get("/v1/web-client/masters/9", accountId = 42).statusCode.value())

    answer = { BusReply.of(it.correlationId, BusReply.Status.BUSY) }
    val busy = get("/v1/web-client/masters/9/bestias", accountId = 42)
    assertEquals(503, busy.statusCode.value())
    assertEquals("2", busy.headers.getFirst(HttpHeaders.RETRY_AFTER))

    answer = {
      Thread.sleep(3_000)
      BusReply.of(it.correlationId, BusReply.Status.NOT_FOUND)
    }
    assertEquals(504, get("/v1/web-client/masters/9/inventory", accountId = 42).statusCode.value())
  }

  @Test
  fun `repeated orders run once in the zone`() {
    val runs = AtomicInteger()
    answer = { request ->
      runs.incrementAndGet()
      val orders = request.query as ZoneQuery.SetOrders
      BusReply.ok(request.correlationId, ZoneAnswer.Orders(orders.playerBestiaId, orders.job.uppercase(), orders.courage.uppercase()))
    }
    val key = UUID.randomUUID().toString()

    val first = put("/v1/web-client/masters/5/bestias/7/orders", mapOf("job" to "guard", "courage" to "bold"), 43, key)
    val second = put("/v1/web-client/masters/5/bestias/7/orders", mapOf("job" to "guard", "courage" to "bold"), 43, key)

    assertEquals(200, first.statusCode.value())
    assertEquals(json(first), json(second))
    assertEquals("GUARD", json(first)["job"].asText())
    assertEquals(1, runs.get())
  }

  @Test
  fun `a bestia is sent along a saved route backwards, and a resting one is a 404`() {
    val orders = ArrayList<ZoneQuery.SendOnJourney>()
    answer = { request ->
      val order = request.query as ZoneQuery.SendOnJourney
      orders.add(order)
      if (order.playerBestiaId == 8L) {
        BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND, "not in the world until its master returns")
      } else {
        BusReply.ok(request.correlationId, ZoneAnswer.Done)
      }
    }
    val route = mapOf("routeKey" to "k3", "reverse" to true)

    val sent = put("/v1/web-client/masters/5/bestias/7/journey", route, 47, UUID.randomUUID().toString())
    val resting = put("/v1/web-client/masters/5/bestias/8/journey", route, 47, UUID.randomUUID().toString())

    assertEquals(204, sent.statusCode.value())
    assertEquals(ZoneQuery.SendOnJourney(5, 7, emptyList(), routeKey = "k3", reverse = true), orders.first())
    assertEquals(404, resting.statusCode.value())
  }

  @Test
  fun `a notebook entry goes to the zone as JSON, comes back as JSON, and a stale write is a conflict`() {
    val puts = ArrayList<ZoneQuery.NotebookPut>()
    answer = { request ->
      val put = request.query as ZoneQuery.NotebookPut
      puts.add(put)
      if (put.baseRevision == 1L) {
        BusReply.of(request.correlationId, BusReply.Status.INVALID, "NOTEBOOK_STALE")
      } else {
        BusReply.ok(request.correlationId, ZoneAnswer.NotebookWritten(4, "k9", put.json.replace("}", ",\"customName\":true}")))
      }
    }
    val mark = mapOf("value" to mapOf("name" to "Ore", "east" to 1.5, "north" to 2.0))

    val added = post("/v1/web-client/masters/5/notebook/marks", mark, 47, UUID.randomUUID().toString())
    val stale = put("/v1/web-client/masters/5/notebook/marks/k9", mark + ("baseRevision" to 1), 47, UUID.randomUUID().toString())

    assertEquals(201, added.statusCode.value())
    assertEquals("k9", json(added)["key"].asText())
    assertEquals(1.5, json(added)["value"]["east"].asDouble())
    assertEquals(true, json(added)["value"]["customName"].asBoolean())
    assertEquals(ZoneQuery.NotebookPut(5, "marks", null, """{"name":"Ore","east":1.5,"north":2.0}""", null), puts.first())
    assertEquals(409, stale.statusCode.value())
  }

  @Test
  fun `a tile crosses the bus once and is then revalidated`() {
    val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
    answer = { request ->
      val query = request.query as ZoneQuery.MapTile
      if (query.ifNoneMatch == "\"e1\"") {
        BusReply(request.correlationId, BusReply.Status.NOT_MODIFIED, ZoneAnswer.Tile("\"e1\"", shared = false))
      } else {
        BusReply.ok(request.correlationId, ZoneAnswer.Tile("\"e1\"", shared = false), png)
      }
    }

    val first = rest.exchange("/v1/web-client/masters/5/map/t/3/1/2.png", HttpMethod.GET, entity(44), ByteArray::class.java)
    assertEquals(200, first.statusCode.value())
    assertContentEquals(png, first.body)
    assertEquals("\"e1\"", first.headers.eTag)

    val conditional = rest.exchange(
      "/v1/web-client/masters/5/map/t/3/1/2.png",
      HttpMethod.GET,
      entity(44, mapOf(HttpHeaders.IF_NONE_MATCH to "\"e1\"")),
      ByteArray::class.java,
    )
    assertEquals(304, conditional.statusCode.value())

    // A browser without the copy is answered from this service's cache, after a 304 from the zone.
    val fromCache = rest.exchange("/v1/web-client/masters/5/map/t/3/1/2.png", HttpMethod.GET, entity(44), ByteArray::class.java)
    assertContentEquals(png, fromCache.body)
    assertEquals("\"e1\"", (asked.last().query as ZoneQuery.MapTile).ifNoneMatch)
  }

  @Test
  fun `a game client's ticket opens the map as its account, and nothing else`() {
    answer = { request ->
      when (val query = request.query) {
        is ZoneQuery.WhoseTicket ->
          if (query.ticket == "live-ticket") BusReply.ok(request.correlationId, ZoneAnswer.TicketOwner(47))
          else BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
        ZoneQuery.MapMeta -> BusReply.ok(request.correlationId, ZoneAnswer.MapInfo("w", 256, 0, 9, (0..9).toList(), 128000.0, 128000.0, 1.0))
        else -> BusReply.ok(request.correlationId, ZoneAnswer.Masters(emptyList()))
      }
    }

    val meta = rest.exchange("/v1/web-client/masters/5/map/meta", HttpMethod.GET, ticketed("live-ticket"), String::class.java)
    assertEquals(200, meta.statusCode.value())
    assertEquals(1.0, json(meta)["metresPerVoxel"].asDouble())
    assertEquals(47L, asked.last().accountId, "the map was asked for as the ticket's account")

    assertEquals(401, rest.exchange("/v1/web-client/masters/5/map/meta", HttpMethod.GET, ticketed("dead-ticket"), String::class.java).statusCode.value())
    // A ticket is no web client token: everything off the map routes refuses it, however the path is spelled.
    for (path in listOf("/v1/web-client/masters", "/v1/web-client/masters/5/bestias", "/v1/web-client/masters/5/map/../bestias")) {
      assertEquals(401, rest.exchange(path, HttpMethod.GET, ticketed("live-ticket"), String::class.java).statusCode.value(), path)
    }
  }

  @Test
  fun `the layers of many tiles are one answer, of the zone's places and services and this service's markers`() {
    val town = ZoneAnswer.MapPlace(HUGE_ID, "SETTLEMENT", 3.0, 4.0, "Ashfen", "TOWN", null)
    val inn = ZoneAnswer.MapService(-HUGE_ID, "INN", "The Boar", 1.0, 2.0, "Ashfen", 6, 22)
    val layers = listOf(
      ZoneAnswer.MapLayers.TileLayers(1, 1, charted = true, shared = false, listOf(town), listOf(inn)),
      ZoneAnswer.MapLayers.TileLayers(0, 0, charted = false, shared = false, emptyList(), emptyList()),
    )
    answer = { answerForLayers(it, "\"z1\"", layers, markerRevision = 7) }

    val response = rest.exchange("$MAP/layers/2?tiles=1.1,0.0", HttpMethod.GET, entity(48), String::class.java)

    assertEquals(200, response.statusCode.value())
    assertTrue(response.headers.cacheControl!!.contains("no-cache") && response.headers.cacheControl!!.contains("private"))
    val (first, second) = json(response)["tiles"].toList()
    assertEquals(listOf(1, 1), listOf(first["x"].asInt(), first["y"].asInt()))
    assertTrue(first["charted"].asBoolean())
    assertTrue(first["markers"].isEmpty)
    assertEquals(HUGE_ID.toString(), first["places"][0]["id"].textValue())
    assertEquals((-HUGE_ID).toString(), first["services"][0]["id"].textValue())
    assertFalse(second["charted"].asBoolean())
    assertEquals(listOf("war:1"), second["markers"].map { it["id"].asText() })
    val query = asked.map { it.query }.filterIsInstance<ZoneQuery.MapLayers>().single()
    assertEquals(listOf(ZoneQuery.MapLayers.TileAt(1, 1), ZoneQuery.MapLayers.TileAt(0, 0)), query.tiles)
  }

  @Test
  fun `the ETag of the layers changes with the zone's part and with the markers, and a current one is a 304`() {
    val path = "$MAP/layers/2?tiles=1.1"
    answer = { answerForLayers(it, "\"z1\"", emptyList(), markerRevision = 7) }
    val etag = rest.exchange(path, HttpMethod.GET, entity(58), String::class.java).headers.eTag!!

    val again = rest.exchange(path, HttpMethod.GET, entity(58, mapOf(HttpHeaders.IF_NONE_MATCH to etag)), String::class.java)
    assertEquals(304, again.statusCode.value())
    assertEquals(etag, again.headers.eTag)
    assertEquals("\"z1\"", asked.map { it.query }.filterIsInstance<ZoneQuery.MapLayers>().last().ifNoneMatch)

    answer = { answerForLayers(it, "\"z2\"", emptyList(), markerRevision = 7) }
    val zoneMoved = rest.exchange(path, HttpMethod.GET, entity(58, mapOf(HttpHeaders.IF_NONE_MATCH to etag)), String::class.java)
    assertEquals(200, zoneMoved.statusCode.value())
    assertNotEquals(etag, zoneMoved.headers.eTag)

    answer = { answerForLayers(it, "\"z1\"", emptyList(), markerRevision = 9_000) }
    val markersMoved = rest.exchange(
      "$path&rev=9000", HttpMethod.GET, entity(58, mapOf(HttpHeaders.IF_NONE_MATCH to etag)), String::class.java
    )
    assertEquals(200, markersMoved.statusCode.value())
    assertNotEquals(etag, markersMoved.headers.eTag)
  }

  @Test
  fun `layers of no tile, of too many or of nonsense are a bad request`() {
    val tooMany = (0..64).joinToString(",") { "$it.0" }

    for (tiles in listOf("", "1", "1.2.3", "a.b", "1.2,", "1.2;3.4", tooMany)) {
      assertEquals(400, get("$MAP/layers/2?tiles=$tiles", accountId = 59).statusCode.value(), tiles)
    }
    assertEquals(400, get("$MAP/layers/2", accountId = 59).statusCode.value())
    assertTrue(asked.isEmpty())
  }

  @Test
  fun `the regions are revalidated against the zone`() {
    val region = ZoneAnswer.MapRegions.Region(12, "Harrow Fells", 81_530.0, 17_407.0, water = false, spanMetres = 14_000.0)
    answer = { request ->
      val query = request.query as ZoneQuery.MapRegions
      if (query.ifNoneMatch == "\"r1\"") {
        BusReply(request.correlationId, BusReply.Status.NOT_MODIFIED, ZoneAnswer.MapRegions("\"r1\"", emptyList()))
      } else {
        BusReply.ok(request.correlationId, ZoneAnswer.MapRegions("\"r1\"", listOf(region)))
      }
    }

    val first = rest.exchange("$MAP/regions", HttpMethod.GET, entity(60), String::class.java)
    assertEquals(200, first.statusCode.value())
    assertTrue(first.headers.cacheControl!!.contains("no-cache") && first.headers.cacheControl!!.contains("private"))
    val listed = json(first)["regions"].single()
    assertEquals("Harrow Fells", listed["name"].asText())
    assertEquals(14_000.0, listed["spanMetres"].asDouble())

    val again = rest.exchange("$MAP/regions", HttpMethod.GET, entity(60, mapOf(HttpHeaders.IF_NONE_MATCH to first.headers.eTag!!)), String::class.java)
    assertEquals(304, again.statusCode.value())
  }

  @Test
  fun `a place found by name is asked for by the text of its id`() {
    val town = ZoneAnswer.MapPlace(-HUGE_ID, "SETTLEMENT", 3.0, 4.0, "Ashfen", "TOWN", null)
    answer = { request ->
      when (val query = request.query) {
        is ZoneQuery.MapFind -> BusReply.ok(request.correlationId, ZoneAnswer.Found(listOf(town)))
        is ZoneQuery.MapPlace ->
          if (query.placeId == -HUGE_ID) BusReply.ok(request.correlationId, ZoneAnswer.PlaceDetail(town, "Harrow Fells", emptyList()))
          else BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
        else -> BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
      }
    }

    val id = json(get("$MAP/find?q=ash", accountId = 61))[0]["id"].textValue()
    val detail = json(get("$MAP/places/$id", accountId = 61))

    assertEquals("Ashfen", detail["place"]["name"].asText())
    assertEquals(id, detail["place"]["id"].textValue())
    assertEquals(400, get("$MAP/places/ashfen", accountId = 61).statusCode.value())
  }

  /** One marker, on tile 0.0 of level 2. */
  private fun answerForLayers(
    request: BusRequest,
    etag: String,
    tiles: List<ZoneAnswer.MapLayers.TileLayers>,
    markerRevision: Long,
  ): BusReply {
    val marker = MapMarker("war:1", MapMarkerStyle.WAR_ZONE, MapShape.Circle(100.0, 100.0, 50.0))
    val id = request.correlationId

    return when (val query = request.query) {
      is ZoneQuery.MapLayers ->
        if (query.ifNoneMatch == etag) BusReply(id, BusReply.Status.NOT_MODIFIED, ZoneAnswer.MapLayers(etag, emptyList()))
        else BusReply.ok(id, ZoneAnswer.MapLayers(etag, tiles))
      ZoneQuery.MapMarkers -> BusReply.ok(id, ZoneAnswer.Markers(markerRevision, listOf(marker)))
      is ZoneQuery.MapCoverage -> BusReply.ok(id, ZoneAnswer.ChartedBlocks(4096.0, emptySet()))
      ZoneQuery.MapMeta -> BusReply.ok(id, ZoneAnswer.MapInfo("w", 256, 0, 9, (0..9).toList(), 128000.0, 128000.0, 1.0))
      else -> BusReply.of(id, BusReply.Status.NOT_FOUND)
    }
  }

  @Test
  fun `a master's guild comes from the zone, with its offline members' whereabouts`() {
    val member = ZoneAnswer.GuildInfo.Member(6, "Cela", 19, "Member", isLeader = false, online = false, "Glimmerwood", 1_700_000_000_000)
    answer = {
      BusReply.ok(it.correlationId, ZoneAnswer.GuildInfo(ZoneAnswer.GuildInfo.Guild("Moonlit Order", 4, "Raid", "", "", listOf(member))))
    }

    val guild = json(get("/v1/web-client/masters/5/guild", accountId = 51))["guild"]

    assertEquals("Moonlit Order", guild["name"].asText())
    assertEquals("Glimmerwood", guild["members"][0]["lastAreaName"].asText())
    assertEquals(ZoneQuery.GuildRoster(5), asked.single().query)
  }

  @Test
  fun `an emblem crosses the bus once, is immutable, and opens to a game client's ticket`() {
    val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
    val hash = "ab".repeat(32)
    answer = { request ->
      when (val query = request.query) {
        is ZoneQuery.WhoseTicket -> BusReply.ok(request.correlationId, ZoneAnswer.TicketOwner(50))
        is ZoneQuery.GuildEmblem -> BusReply.ok(request.correlationId, ZoneAnswer.Emblem(query.hash), png)
        else -> BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
      }
    }

    val first = rest.exchange("/v1/web-client/emblems/$hash.png", HttpMethod.GET, ticketed("live-ticket"), ByteArray::class.java)
    assertEquals(200, first.statusCode.value())
    assertContentEquals(png, first.body)
    assertTrue(first.headers.cacheControl!!.contains("immutable"))
    assertEquals("nosniff", first.headers.getFirst("X-Content-Type-Options"))

    val again = rest.exchange("/v1/web-client/emblems/$hash.png", HttpMethod.GET, entity(50), ByteArray::class.java)
    assertContentEquals(png, again.body)
    assertEquals(1, asked.count { it.query is ZoneQuery.GuildEmblem })

    assertEquals(400, rest.exchange("/v1/web-client/emblems/not-a-hash.png", HttpMethod.GET, entity(50), String::class.java).statusCode.value())
  }

  @Test
  fun `a written text crosses the bus once and is kept for good, a fallback is not`() {
    val textId = "ab".repeat(16)
    answer = { request ->
      when (val query = request.query) {
        is ZoneQuery.WhoseTicket -> BusReply.ok(request.correlationId, ZoneAnswer.TicketOwner(50))
        is ZoneQuery.Text -> BusReply.ok(request.correlationId, ZoneAnswer.Text(query.textId, "en", "Here lies {name}, käse."))
        else -> BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
      }
    }

    val first = rest.exchange("/v1/web-client/texts/$textId/en", HttpMethod.GET, ticketed("live-ticket"), String::class.java)
    assertEquals(200, first.statusCode.value())
    assertEquals("Here lies {name}, käse.", first.body)
    assertEquals("en", first.headers.getFirst(HttpHeaders.CONTENT_LANGUAGE))
    assertTrue(first.headers.cacheControl!!.contains("immutable"))

    rest.exchange("/v1/web-client/texts/$textId/en", HttpMethod.GET, entity(50), String::class.java)
    assertEquals(1, asked.count { it.query == ZoneQuery.Text(textId, "en") })

    val fallback = rest.exchange("/v1/web-client/texts/$textId/de", HttpMethod.GET, entity(50), String::class.java)
    assertEquals("en", fallback.headers.getFirst(HttpHeaders.CONTENT_LANGUAGE))
    assertFalse(fallback.headers.cacheControl!!.contains("immutable"))
    rest.exchange("/v1/web-client/texts/$textId/de", HttpMethod.GET, entity(50), String::class.java)
    assertEquals(2, asked.count { it.query == ZoneQuery.Text(textId, "de") })

    assertEquals(400, rest.exchange("/v1/web-client/texts/not-an-id/en", HttpMethod.GET, entity(50), String::class.java).statusCode.value())
  }

  @Test
  fun `a fully charted tile is public and immutable`() {
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.Tile("\"shared\"", shared = true), byteArrayOf(1, 2, 3)) }

    val tile = rest.exchange("/v1/web-client/masters/5/map/t/9/0/0.png", HttpMethod.GET, entity(49), ByteArray::class.java)

    val cacheControl = tile.headers.cacheControl!!
    assertTrue(cacheControl.contains("public") && cacheControl.contains("immutable"), cacheControl)
  }

  @Test
  fun `a habitat overlay opens to a game client's ticket and is never public`() {
    answer = { request ->
      when (val query = request.query) {
        is ZoneQuery.WhoseTicket -> BusReply.ok(request.correlationId, ZoneAnswer.TicketOwner(50))
        is ZoneQuery.HabitatTile ->
          BusReply.ok(request.correlationId, ZoneAnswer.Tile("\"h${query.speciesId}\"", shared = true), byteArrayOf(1, 2, 3))
        else -> BusReply.of(request.correlationId, BusReply.Status.NOT_FOUND)
      }
    }

    val tile = rest.exchange("/v1/web-client/masters/5/map/h/1/2/3/-4.png", HttpMethod.GET, ticketed("t"), ByteArray::class.java)

    assertEquals(200, tile.statusCode.value())
    assertEquals(ZoneQuery.HabitatTile(5, 1, 2, 3, -4, null), asked.last().query)
    val cacheControl = tile.headers.cacheControl!!
    assertTrue(cacheControl.contains("private") && cacheControl.contains("no-cache"), cacheControl)
  }

  @Test
  fun `the socket carries the account's events, including those it missed`() {
    val frames = CopyOnWriteArrayList<JsonNode>()
    val socket = connect(45, lastEventId = null, frames)
    await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "ready" } }
    val lastSeen = frames.first { it["type"].asText() == "ready" }["lastEventId"].asText()

    events.publish(ZoneEvent.OrdersChanged(accountId = 45, masterId = 5, playerBestiaId = 7, job = "GUARD", courage = "BOLD"))
    events.publish(ZoneEvent.OrdersChanged(accountId = 99, masterId = 6, playerBestiaId = 8, job = "GUARD", courage = "BOLD"))

    await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "event" } }
    val event = frames.first { it["type"].asText() == "event" }["event"]
    assertEquals("OrdersChanged", event["type"].asText())
    assertEquals(7, event["data"]["playerBestiaId"].asInt())
    assertTrue(event["data"]["accountId"] == null)
    socket.close()

    val replayed = CopyOnWriteArrayList<JsonNode>()
    connect(45, lastEventId = lastSeen, replayed).use {
      await().atMost(Duration.ofSeconds(5)).until { replayed.any { it["type"].asText() == "ready" } }
      assertEquals(1, replayed.count { it["type"].asText() == "event" })
    }
  }

  @Test
  fun `an account away from the game is notified once per event it wants`() {
    val subscription = mapOf(
      "endpoint" to "https://fcm.googleapis.com/fcm/send/${UUID.randomUUID()}",
      "keys" to mapOf("p256dh" to "BPC8EVmzvqSQvPRBDi7FjAQqyAJGZsxH9jKT16aTDbUK79Vg4h1rwiPXhadB5_X6i1fOj0--Na1QGZJdQgNlfko", "auth" to "AAAAAAAAAAAAAAAAAAAAAA"),
    )
    assertEquals(201, post("/v1/web-client/push/subscriptions", subscription, accountId = 46).statusCode.value())
    val internal = mapOf("endpoint" to "https://10.0.0.1/steal", "keys" to subscription["keys"])
    assertEquals(400, post("/v1/web-client/push/subscriptions", internal, accountId = 46).statusCode.value())

    events.publish(ZoneEvent.HomeFell(accountId = 46, masterId = 5, masterName = "Ayla", fallen = "Ashfen", newHome = "Brook"))
    events.publish(ZoneEvent.OrdersChanged(accountId = 46, masterId = 5, playerBestiaId = 7, job = "GUARD", courage = "BOLD"))
    val stuck = MapPoint(1.0, 2.0)
    events.publish(ZoneEvent.JourneyEnded(46, 5, 7, "Rex", "wolf", null, "STUCK", stuck, whilePlaying = false))
    events.publish(ZoneEvent.JourneyEnded(46, 5, 7, "Rex", "wolf", null, null, stuck, whilePlaying = true))

    await().atMost(Duration.ofSeconds(10)).until { push.sent.size >= 2 }
    Thread.sleep(500)
    assertEquals(2, push.sent.size, "the arrival seen in the game is not pushed")
    assertTrue(push.sent[0].second.contains("Ashfen has fallen"))
    assertTrue(push.sent[1].second.contains("Rex is stuck"))
  }

  @Test
  fun `an account keeps its ten newest push subscriptions`() {
    val endpoints = List(12) { "https://fcm.googleapis.com/fcm/send/device-$it" }
    for (endpoint in endpoints) {
      assertEquals(201, post("/v1/web-client/push/subscriptions", subscriptionOf(endpoint), accountId = 57).statusCode.value())
    }

    assertEquals(endpoints.takeLast(10).toSet(), subscriptions.findAllByAccountId(57).map { it.endpoint }.toSet())
  }

  @Test
  fun `while Valkey is away a call is answered 503 after a short wait`() {
    val valkey = ApiTestContainers.valkey
    valkey.dockerClient.pauseContainerCmd(valkey.containerId).exec()
    try {
      assertTimeout(Duration.ofSeconds(10)) {
        assertEquals(503, get("/v1/web-client/masters", accountId = 58).statusCode.value())
        assertEquals(503, get("/v1/web-client/world", accountId = 58).statusCode.value())
      }
    } finally {
      valkey.dockerClient.unpauseContainerCmd(valkey.containerId).exec()
    }

    answer = { BusReply.ok(it.correlationId, ZoneAnswer.Masters(emptyList())) }
    await().atMost(Duration.ofSeconds(10)).until { get("/v1/web-client/masters", accountId = 58).statusCode.value() == 200 }
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.WorldData("Arvel", 12, null, null)) }
    await().atMost(Duration.ofSeconds(10)).until { get("/v1/web-client/world", accountId = 58).statusCode.value() == 200 }
  }

  @Test
  fun `a chat line from the app is said in the zone, and its refusals become statuses`() {
    var refusal: String? = null
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.ChatSent(refusal)) }
    val line = mapOf("channel" to "PARTY", "text" to "on my way")

    assertEquals(204, post("/v1/web-client/masters/5/chat", line, accountId = 50, idempotencyKey = UUID.randomUUID().toString()).statusCode.value())
    assertEquals(ZoneQuery.SendChat(5, "PARTY", "on my way"), asked.single().query)
    assertEquals(50L, asked.single().accountId)

    refusal = ZoneAnswer.ChatSent.NOT_IN_PARTY
    assertEquals(409, post("/v1/web-client/masters/5/chat", line, accountId = 50, idempotencyKey = UUID.randomUUID().toString()).statusCode.value())

    refusal = ZoneAnswer.ChatSent.CHAT_LOCKED
    assertEquals(403, post("/v1/web-client/masters/5/chat", line, accountId = 50, idempotencyKey = UUID.randomUUID().toString()).statusCode.value())
  }

  @Test
  fun `a whisper from the app is said in the zone, and its refusals become statuses`() {
    var refusal: String? = null
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.ChatSent(refusal)) }
    val whisper = mapOf("targetName" to "Åsa Lind", "text" to "psst")
    fun send() = post("/v1/web-client/masters/5/chat/whisper", whisper, accountId = 56, idempotencyKey = UUID.randomUUID().toString())

    assertEquals(204, send().statusCode.value())
    assertEquals(ZoneQuery.SendWhisper(5, "Åsa Lind", "psst"), asked.single().query)
    assertEquals(56L, asked.single().accountId)

    refusal = ZoneAnswer.ChatSent.TARGET_UNAVAILABLE
    assertEquals(409, send().statusCode.value())

    refusal = ZoneAnswer.ChatSent.CHAT_LOCKED
    assertEquals(403, send().statusCode.value())
  }

  /** The zone reads the mark to tell whether a whisper to a player away from the game has anywhere to go. */
  @Test
  fun `an open app is marked for the zone to see`() {
    val apps = ValkeyAppPresence(zoneClient)
    assertFalse(apps.isOpen(57))

    val frames = CopyOnWriteArrayList<JsonNode>()
    connect(57, lastEventId = null, frames).use {
      await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "ready" } }

      assertTrue(apps.isOpen(57))
    }
    apps.close()
  }

  @Test
  fun `a letter from the app is sent by the zone, and its refusals become statuses`() {
    var refusal: String? = null
    answer = { BusReply.ok(it.correlationId, ZoneAnswer.LetterSent(refusal)) }
    val letter = mapOf("recipientName" to "Mira", "subject" to "Bridge", "body" to "It is down.")
    fun send() = post("/v1/web-client/masters/5/letters", letter, accountId = 53, idempotencyKey = UUID.randomUUID().toString())

    assertEquals(204, send().statusCode.value())
    assertEquals(ZoneQuery.SendLetter(5, "Mira", "Bridge", "It is down."), asked.single().query)

    val statuses = mapOf(
      ZoneAnswer.LetterSent.CHAT_LOCKED to 403,
      ZoneAnswer.LetterSent.RECIPIENT_UNKNOWN to 422,
      ZoneAnswer.LetterSent.RECIPIENT_FULL to 409,
      ZoneAnswer.LetterSent.CANNOT_AFFORD to 402,
    )
    for ((why, status) in statuses) {
      refusal = why
      assertEquals(status, send().statusCode.value(), why)
    }
  }

  @Test
  fun `a survey from the app answers its needle game, and its refusals become statuses`() {
    var refusal: String? = null
    answer = { request ->
      when {
        refusal != null -> BusReply.of(request.correlationId, BusReply.Status.INVALID, refusal)
        request.query is ZoneQuery.StartSurvey -> BusReply.ok(request.correlationId, ZoneAnswer.SurveyGame(3, 1800, 20, listOf(-40, 0, 65)))
        else -> BusReply.ok(request.correlationId, ZoneAnswer.SurveyOutcome("WON"))
      }
    }
    fun start() = post("/v1/web-client/masters/5/theodolites/3/survey", mapOf("km" to 3), accountId = 55, idempotencyKey = UUID.randomUUID().toString())

    val game = start()
    assertEquals(200, game.statusCode.value())
    assertEquals(1800, json(game)["swingPeriodMs"].asInt())
    assertEquals(ZoneQuery.StartSurvey(5, structureId = 3, km = 3), asked.single().query)

    val stops = post("/v1/web-client/masters/5/theodolites/3/survey/stops", mapOf("stopsMs" to listOf(10, 20, 30)), 55, UUID.randomUUID().toString())
    assertEquals("WON", json(stops)["outcome"].asText())
    assertEquals(ZoneQuery.SurveyStops(5, structureId = 3, stopsMs = listOf(10, 20, 30)), asked.last().query)

    val statuses = mapOf("SURVEY_TIER_LOCKED" to 403, "SURVEY_NO_THEODOLITE" to 409, "SKILL_MISSING_REAGENT" to 422, "SKILL_INVALID_CHOICE" to 400)
    for ((why, status) in statuses) {
      refusal = why
      assertEquals(status, start().statusCode.value(), why)
    }
  }

  @Test
  fun `a letter wakes an account away from the game`() {
    val subscription = mapOf(
      "endpoint" to "https://fcm.googleapis.com/fcm/send/${UUID.randomUUID()}",
      "keys" to mapOf("p256dh" to "BPC8EVmzvqSQvPRBDi7FjAQqyAJGZsxH9jKT16aTDbUK79Vg4h1rwiPXhadB5_X6i1fOj0--Na1QGZJdQgNlfko", "auth" to "AAAAAAAAAAAAAAAAAAAAAA"),
    )
    assertEquals(201, post("/v1/web-client/push/subscriptions", subscription, accountId = 54).statusCode.value())

    events.publish(ZoneEvent.LetterArrived(accountId = 54, masterId = 5, letterId = 3, senderName = "Mira", subject = "Bridge"))

    await().atMost(Duration.ofSeconds(10)).until { push.sent.any { it.first == 54L } }
    assertTrue(push.sent.single { it.first == 54L }.second.contains("A letter from Mira"))
  }

  @Test
  fun `a notebook write reaches the app's socket with its entry, and is replayed to one that was away`() {
    val frames = CopyOnWriteArrayList<JsonNode>()
    val socket = connect(52, lastEventId = null, frames)
    await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "ready" } }
    val lastSeen = frames.first { it["type"].asText() == "ready" }["lastEventId"].asText()

    val route = """{"name":"Ore run","customName":true,"waypoints":[]}"""
    events.publish(ZoneEvent.NotebookChanged(52, masterId = 5, collection = "routes", key = "k1", revision = 3, deleted = false, json = route))

    await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "event" } }
    val event = frames.first { it["type"].asText() == "event" }["event"]
    assertEquals("NotebookChanged", event["type"].asText())
    assertEquals("routes", event["data"]["collection"].asText())
    assertEquals(3, event["data"]["revision"].asInt())
    assertEquals(route, event["data"]["json"].asText())
    socket.close()

    val replayed = CopyOnWriteArrayList<JsonNode>()
    connect(52, lastEventId = lastSeen, replayed).use {
      await().atMost(Duration.ofSeconds(5)).until { replayed.any { it["type"].asText() == "ready" } }
      assertEquals("k1", replayed.single { it["type"].asText() == "event" }["event"]["data"]["key"].asText())
    }
  }

  @Test
  fun `chat reaches the socket and is never pushed`() {
    val subscription = mapOf(
      "endpoint" to "https://fcm.googleapis.com/fcm/send/${UUID.randomUUID()}",
      "keys" to mapOf("p256dh" to "BPC8EVmzvqSQvPRBDi7FjAQqyAJGZsxH9jKT16aTDbUK79Vg4h1rwiPXhadB5_X6i1fOj0--Na1QGZJdQgNlfko", "auth" to "AAAAAAAAAAAAAAAAAAAAAA"),
    )
    assertEquals(201, post("/v1/web-client/push/subscriptions", subscription, accountId = 51).statusCode.value())
    val frames = CopyOnWriteArrayList<JsonNode>()
    connect(51, lastEventId = null, frames).use {
      await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "ready" } }

      events.publish(ZoneEvent.ChatLine(accountId = 51, masterId = 5, channel = "GUILD", senderName = "Ayla", text = "hi", sentAtEpochMs = 1))

      await().atMost(Duration.ofSeconds(5)).until { frames.any { it["type"].asText() == "event" } }
      val event = frames.first { it["type"].asText() == "event" }["event"]
      assertEquals("ChatLine", event["type"].asText())
      assertEquals("hi", event["data"]["text"].asText())
      assertEquals("GUILD", event["data"]["channel"].asText())
    }
    Thread.sleep(500)
    assertTrue(push.sent.none { it.first == 51L })
  }

  private fun subscriptionOf(endpoint: String): Map<String, Any> {
    val keys = mapOf(
      "p256dh" to "BPC8EVmzvqSQvPRBDi7FjAQqyAJGZsxH9jKT16aTDbUK79Vg4h1rwiPXhadB5_X6i1fOj0--Na1QGZJdQgNlfko",
      "auth" to "AAAAAAAAAAAAAAAAAAAAAA",
    )
    return mapOf("endpoint" to endpoint, "keys" to keys)
  }

  private fun connect(accountId: Long, lastEventId: String?, frames: MutableList<JsonNode>): WebSocketSession {
    val handler = object : TextWebSocketHandler() {
      override fun handleTextMessage(session: WebSocketSession, message: TextMessage) {
        frames.add(mapper.readTree(message.payload))
      }
    }
    val socket = StandardWebSocketClient().execute(handler, "ws://localhost:$port/v1/web-client/ws").get(5, TimeUnit.SECONDS)
    socket.sendMessage(TextMessage(mapper.writeValueAsString(mapOf("type" to "auth", "token" to token(accountId), "lastEventId" to lastEventId))))
    return socket
  }

  private fun get(path: String, accountId: Long = 1, token: String = token(accountId)): ResponseEntity<String> {
    return rest.exchange(path, HttpMethod.GET, HttpEntity<Void>(headers(token)), String::class.java)
  }

  private fun post(path: String, body: Any, accountId: Long, idempotencyKey: String? = null): ResponseEntity<String> {
    val headers = headers(token(accountId)).apply { idempotencyKey?.let { set("Idempotency-Key", it) } }
    return rest.exchange(path, HttpMethod.POST, HttpEntity(body, headers), String::class.java)
  }

  private fun put(path: String, body: Any, accountId: Long, idempotencyKey: String): ResponseEntity<String> {
    val headers = headers(token(accountId)).apply { set("Idempotency-Key", idempotencyKey) }
    return rest.exchange(path, HttpMethod.PUT, HttpEntity(body, headers), String::class.java)
  }

  private fun entity(accountId: Long, extra: Map<String, String> = emptyMap()): HttpEntity<Void> {
    return HttpEntity(headers(token(accountId)).apply { extra.forEach { (name, value) -> set(name, value) } })
  }

  private fun ticketed(ticket: String): HttpEntity<Void> {
    return HttpEntity(HttpHeaders().apply { set(HttpHeaders.AUTHORIZATION, "Ticket $ticket") })
  }

  private fun headers(token: String): HttpHeaders {
    return HttpHeaders().apply {
      setBearerAuth(token)
      contentType = MediaType.APPLICATION_JSON
    }
  }

  private fun json(response: ResponseEntity<String>): JsonNode {
    return mapper.readTree(response.body)
  }

  /** Minted as login-server mints it. */
  private fun token(accountId: Long): String {
    val key = Keys.hmacShaKeyFor("api-test-web-client-secret-long-enough-for-hmac".toByteArray(StandardCharsets.UTF_8))
    return Jwts.builder()
      .subject(accountId.toString())
      .issuer("login")
      .audience().add("web-client").and()
      .issuedAt(Date())
      .expiration(Date(System.currentTimeMillis() + 600_000))
      .signWith(key)
      .compact()
  }

  private companion object {
    const val MAP = "/v1/web-client/masters/5/map"

    /** More than a JSON number keeps in a browser, as the generator's ids are. */
    const val HUGE_ID = 4_611_716_599_668_334_592L
  }
}
