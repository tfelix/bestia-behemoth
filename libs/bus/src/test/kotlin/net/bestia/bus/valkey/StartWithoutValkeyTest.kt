package net.bestia.bus.valkey

import io.lettuce.core.RedisClient
import io.lettuce.core.RedisException
import io.lettuce.core.RedisURI
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.LoginCommand
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.contract.ZoneQuery
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.net.ServerSocket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** What a server holds of the bus can be built while nothing answers, and works once Valkey is there. */
@Testcontainers
class StartWithoutValkeyTest {

  private val uri = RedisURI.create("redis://${valkey.host}:${unusedPort()}")
  private val client = RedisClient.create(uri)
  private val event = ZoneEvent.ConstructionDone(accountId = ACCOUNT, masterId = 5, kind = "WORKBENCH")

  @AfterEach
  fun shutDown() {
    client.shutdown()
  }

  @Test
  fun `a question fails while Valkey is away and is answered once it is there`() {
    val directory = ValkeyDirectory(client)
    val bus = ValkeyNodeBus(client, directory, defaultNode = "late-node", instanceId = "late")

    val failure = assertThrows<ExecutionException> { bus.ask(ACCOUNT, ZoneQuery.ListMasters).get(5, TimeUnit.SECONDS) }
    assertIs<RedisException>(failure.cause)

    valkeyIsThere()
    val server = ValkeyRequestServer(client, "late-node", { BusReply.ok(it.correlationId, ZoneAnswer.Masters(emptyList())) })
    await().atMost(Duration.ofSeconds(10)).ignoreExceptions().until {
      bus.ask(ACCOUNT, ZoneQuery.ListMasters).get(5, TimeUnit.SECONDS).status == BusReply.Status.OK
    }

    server.close()
    bus.close()
    directory.close()
  }

  @Test
  fun `a login command fails while Valkey is away`() {
    val bus = ValkeyLoginBus(client, "late")

    val sent = bus.send(ACCOUNT, LoginCommand.Holds("gm"), Duration.ofSeconds(5))

    assertIs<RedisException>(assertThrows<ExecutionException> { sent.get(5, TimeUnit.SECONDS) }.cause)
    bus.close()
  }

  @Test
  fun `presence and directory throw while Valkey is away and answer once it is there`() {
    val directory = ValkeyDirectory(client)
    val presence = ValkeyAppPresence(client)
    assertThrows<RedisException> { directory.nodeOf(ACCOUNT) }
    assertThrows<RedisException> { presence.isOpen(ACCOUNT) }

    valkeyIsThere()

    await().atMost(Duration.ofSeconds(10)).ignoreExceptions().until { !presence.isOpen(ACCOUNT) }
    await().atMost(Duration.ofSeconds(10)).ignoreExceptions().untilAsserted { assertNull(directory.nodeOf(ACCOUNT)) }
    directory.close()
    presence.close()
  }

  @Test
  fun `readers started while Valkey is away read once it is there`() {
    val reader = ValkeyStreamReader(client, "late-start-stream", ZoneEvent::class.java)
    val tailed = CopyOnWriteArrayList<ZoneEvent>()
    val consumed = CopyOnWriteArrayList<ZoneEvent>()
    reader.tail("late") { tailed += it.payload }
    reader.consume("late-group", "c1") { consumed += it.payload }

    valkeyIsThere()
    val appender = ValkeyStreamAppender<ZoneEvent>(client, "late-start-stream", { it.accountId })
    await().atMost(Duration.ofSeconds(20)).until {
      appender.append(event)
      Thread.sleep(500)
      tailed.isNotEmpty() && consumed.isNotEmpty()
    }

    assertEquals(event, tailed.first())
    assertEquals(event, consumed.first())
    appender.close()
    reader.close()
  }

  private fun valkeyIsThere() {
    uri.port = valkey.getMappedPort(6379)
  }

  companion object {
    private const val ACCOUNT = 42L

    @Container
    @JvmStatic
    val valkey: GenericContainer<*> = GenericContainer("valkey/valkey:8.1").withExposedPorts(6379)

    private fun unusedPort(): Int {
      return ServerSocket(0).use { it.localPort }
    }
  }
}
