package net.bestia.bus.valkey

import io.lettuce.core.Range
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisCommandExecutionException
import io.lettuce.core.RedisURI
import net.bestia.bus.BusKeys
import net.bestia.bus.NodeNotice
import net.bestia.bus.StreamEntry
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.KickOrder
import net.bestia.bus.contract.LastWorld
import net.bestia.bus.contract.LoginCommand
import net.bestia.bus.contract.LoginReply
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.MountableFile
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The ACL file the dev Valkey runs with lets each service do exactly its part of the bus. */
@Testcontainers
class ValkeyAclTest {

  @Test
  fun `the zone and the api-server users can each play their part`() {
    val zone = connect("zone", "zone-dev-password")
    val api = connect("api", "api-dev-password")

    val directory = ValkeyDirectory(zone)
    directory.register(listOf(7L), "acl-node", ttlSeconds = 30)
    val server = ValkeyRequestServer(zone, "acl-node", { BusReply.ok(it.correlationId, ZoneAnswer.Orders(1, "GUARD", "TIMID")) })
    val publisher = ValkeyEventPublisher(zone)

    val bus = ValkeyNodeBus(api, ValkeyDirectory(api), defaultNode = "acl-node", instanceId = "acl-api")
    val reader = ValkeyStreamReader(api, BusKeys.EVENTS, ZoneEvent::class.java)
    val consumed = CopyOnWriteArrayList<StreamEntry<ZoneEvent>>()
    reader.consume("acl-group", "c1") { consumed += it }

    val write = ZoneQuery.SetOrders(masterId = 1, playerBestiaId = 1, job = "GUARD", courage = "TIMID")
    assertEquals(BusReply.Status.OK, bus.ask(7L, write, idempotencyKey = "k").get(5, TimeUnit.SECONDS).status)

    Thread.sleep(500)
    publisher.publish(ZoneEvent.Presence(accountId = 7L, masterId = 1, inWorld = true))
    await().atMost(Duration.ofSeconds(10)).until { consumed.size == 1 }

    listOf(reader, bus, publisher, server, directory).forEach { it.close() }
    zone.shutdown()
    api.shutdown()
  }

  @Test
  fun `the zone posts its notice and the homes, and the login server only reads them`() {
    val zone = connect("zone", "zone-dev-password")
    val login = connect("login", "login-dev-password")

    val posting = ValkeyNodeBoard(zone)
    posting.post(NodeNotice("acl-node", "host:8090", simulatesWorld = true, players = 4), ttlSeconds = 30)
    posting.post(NodeNotice("acl-gateway", "other:8090", simulatesWorld = false, players = 0), ttlSeconds = 30)
    posting.rememberHome(listOf(7L), "acl-node", ttlSeconds = 30)

    val reading = ValkeyNodeBoard(login)
    assertEquals(
      setOf(
        NodeNotice("acl-node", "host:8090", simulatesWorld = true, players = 4),
        NodeNotice("acl-gateway", "other:8090", simulatesWorld = false, players = 0),
      ),
      reading.notices().toSet(),
    )
    assertEquals("acl-node", reading.homeOf(7L))
    assertEquals(null, reading.homeOf(8L))
    assertThrows<RedisCommandExecutionException> { reading.rememberHome(listOf(8L), "acl-node", ttlSeconds = 30) }

    posting.close()
    reading.close()
    zone.shutdown()
    login.shutdown()
  }

  /** Only the app marks are the api-server's to write; the directory and the stream stay the zone's. */
  @Test
  fun `the api-server marks an open app for the zone to read, and writes nothing else`() {
    val zone = connect("zone", "zone-dev-password")
    val api = connect("api", "api-dev-password")

    val marks = ValkeyAppPresence(api)
    marks.markOpen(listOf(7L), ttlSeconds = 30)
    val seen = ValkeyAppPresence(zone)
    assertTrue(seen.isOpen(7L))
    assertFalse(seen.isOpen(8L))

    api.connect().use { connection ->
      assertThrows<RedisCommandExecutionException> { connection.sync().set(BusKeys.directory(7L), "elsewhere") }
      assertThrows<RedisCommandExecutionException> { connection.sync().set(BusKeys.EVENTS, "gone") }
      assertThrows<RedisCommandExecutionException> { connection.sync().del(BusKeys.appOpen(7L)) }
    }

    listOf(marks, seen).forEach { it.close() }
    zone.shutdown()
    api.shutdown()
  }

  @Test
  fun `the login user can append a kick for the zone, and do nothing else`() {
    val login = connect("login", "login-dev-password")
    val zone = connect("zone", "zone-dev-password")

    val kicks = ValkeyStreamReader(zone, BusKeys.KICKS, KickOrder::class.java)
    val received = CopyOnWriteArrayList<StreamEntry<KickOrder>>()
    kicks.consume(BusKeys.kickGroup("acl-node"), "acl-node") { received += it }
    Thread.sleep(500)

    val appender = ValkeyStreamAppender<KickOrder>(login, BusKeys.KICKS, { it.accountId })
    val order = KickOrder(accountId = 7L, reason = "BANNED", kickedAtEpochMs = 1_000L)
    appender.append(order)
    await().atMost(Duration.ofSeconds(10)).until { received.size == 1 }
    assertEquals(order, received.single().payload)

    login.connect().use { connection ->
      assertThrows<RedisCommandExecutionException> { connection.sync().xrange(BusKeys.KICKS, Range.unbounded()) }
      assertThrows<RedisCommandExecutionException> { connection.sync().xadd(BusKeys.EVENTS, mapOf("a" to "b")) }
    }

    // The api-server follows the kicks too, to refuse a kicked account's web client tokens, but may not forge one.
    val api = connect("api", "api-dev-password")
    api.connect().use { connection ->
      assertEquals(1, connection.sync().xrange(BusKeys.KICKS, Range.unbounded()).size)
      assertThrows<RedisCommandExecutionException> { connection.sync().xadd(BusKeys.KICKS, mapOf("a" to "b")) }
    }
    api.shutdown()

    listOf(kicks, appender).forEach { it.close() }
    login.shutdown()
    zone.shutdown()
  }

  @Test
  fun `the api-server sends GM commands that only the login user may serve`() {
    val login = connect("login", "login-dev-password")
    val api = connect("api", "api-dev-password")
    val zone = connect("zone", "zone-dev-password")

    val server = ValkeyLoginCommandServer(login, { _, _ -> LoginReply.Outcome.DONE })
    await().atMost(Duration.ofSeconds(10)).until { server.isListening }
    val bus = ValkeyLoginBus(api, instanceId = "acl-api")

    val ban = LoginCommand.Ban(targetAccountId = 9, note = "acl", durationHours = null)
    assertEquals(LoginReply.Outcome.DONE, bus.send(7, ban).get(5, TimeUnit.SECONDS))

    zone.connect().use { connection ->
      assertThrows<RedisCommandExecutionException> { connection.sync().publish(BusKeys.LOGIN_COMMANDS, "{}") }
    }
    login.connect().use { connection ->
      assertThrows<RedisCommandExecutionException> { connection.sync().publish(BusKeys.replies("acl-api"), "{}") }
      assertThrows<RedisCommandExecutionException> { connection.sync().set(BusKeys.KICKS, "gone") }
    }

    listOf(bus, server).forEach { it.close() }
    listOf(login, api, zone).forEach { it.shutdown() }
  }

  @Test
  fun `the zone marks a rebirth that the login user may read but not write`() {
    val login = connect("login", "login-dev-password")
    val zone = connect("zone", "zone-dev-password")
    val zoneSide = ValkeyWorldRebirth(zone)
    val loginSide = ValkeyWorldRebirth(login)

    zoneSide.begin(LAST_WORLD)
    assertTrue(loginSide.isUnderway())
    assertThrows<RedisCommandExecutionException> { loginSide.end() }

    zoneSide.end()
    assertFalse(loginSide.isUnderway())

    listOf(zoneSide, loginSide).forEach { it.close() }
    login.shutdown()
    zone.shutdown()
  }

  @Test
  fun `the api-server reads how the last world ended, during the rebirth and after it`() {
    val api = connect("api", "api-dev-password")
    val zone = connect("zone", "zone-dev-password")
    val zoneSide = ValkeyWorldRebirth(zone)
    val apiSide = ValkeyWorldRebirth(api)

    zoneSide.begin(LAST_WORLD)
    assertTrue(apiSide.isUnderway())
    assertEquals(LAST_WORLD, apiSide.lastWorld())
    assertThrows<RedisCommandExecutionException> { apiSide.end() }

    zoneSide.end()
    assertFalse(apiSide.isUnderway())
    assertEquals(LAST_WORLD, apiSide.lastWorld())

    listOf(zoneSide, apiSide).forEach { it.close() }
    api.shutdown()
    zone.shutdown()
  }

  @Test
  fun `a login token can be claimed once, and only by a zone`() {
    val zone = connect("zone", "zone-dev-password")
    val otherZone = connect("zone", "zone-dev-password")
    val api = connect("api", "api-dev-password")

    val onOneNode = ValkeyUsedLoginTokens(zone)
    val onAnotherNode = ValkeyUsedLoginTokens(otherZone)
    assertTrue(onOneNode.claim("token-1", ttlSeconds = 30))
    assertFalse(onAnotherNode.claim("token-1", ttlSeconds = 30))
    assertTrue(onAnotherNode.claim("token-2", ttlSeconds = 30))

    val forged = ValkeyUsedLoginTokens(api)
    assertThrows<ExecutionException> { forged.claim("token-3", ttlSeconds = 30) }

    listOf(onOneNode, onAnotherNode, forged).forEach { it.close() }
    listOf(zone, otherZone, api).forEach { it.shutdown() }
  }

  private fun connect(user: String, password: String): RedisClient {
    val uri = RedisURI.Builder.redis(valkey.host, valkey.getMappedPort(6379))
      .withAuthentication(user, password.toCharArray())
      .build()
    return RedisClient.create(uri)
  }

  companion object {
    private val LAST_WORLD = LastWorld("Genesis", "VOID_TEAR", "LOST", 300, 100, 2, 1_800_000_000_000)

    private val aclFile = Path.of("../../servers/zone-server/valkey/users.acl").toAbsolutePath()

    @Container
    @JvmStatic
    val valkey: GenericContainer<*> = GenericContainer("valkey/valkey:8.1")
      .withCopyFileToContainer(MountableFile.forHostPath(aclFile), "/etc/valkey/users.acl")
      .withCommand("valkey-server", "--aclfile", "/etc/valkey/users.acl")
      .withExposedPorts(6379)
  }
}
