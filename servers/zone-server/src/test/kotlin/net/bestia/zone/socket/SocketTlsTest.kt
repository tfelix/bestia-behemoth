package net.bestia.zone.socket

import io.netty.bootstrap.ServerBootstrap
import io.netty.channel.Channel
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.nio.NioServerSocketChannel
import net.bestia.protocol.AuthenticationProto
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.session.HttpTicketService
import net.bestia.zone.session.LocalClientInbound
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.springframework.context.ApplicationEventPublisher
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SocketTlsTest {

  @TempDir
  lateinit var dir: File

  @Test
  fun `an encrypted client is answered through the whole pipeline`() {
    val store = writeCertificate("zone")

    withServer(config("zone")) { address ->
      val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
      val tls = SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }

      (tls.socketFactory.createSocket("localhost", address.port) as SSLSocket).use { socket ->
        socket.soTimeout = 10_000
        assertEquals("PROTOCOL_MISMATCH", refusalOfAnOutdatedClient(socket))
        assertEquals("TLSv1.3", socket.session.protocol)
      }
    }
  }

  @Test
  fun `a client that does not encrypt gets no game message`() {
    writeCertificate("zone")

    withServer(config("zone")) { address ->
      Socket("localhost", address.port).use { socket ->
        socket.soTimeout = 10_000
        assertThrows<Exception> { refusalOfAnOutdatedClient(socket) }
      }
    }
  }

  @Test
  fun `without the certificate a connection is refused rather than served unencrypted`() {
    val channel = EmbeddedChannel(ZoneChannelInitializer(contextOf(config("missing"))))

    assertFalse(channel.isActive)
  }

  @Test
  fun `a certificate that arrives or changes later is picked up`() {
    var now = 0L
    val tls = SocketTls(config("zone")) { now }
    val allocator = EmbeddedChannel().alloc()
    assertNull(tls.newHandler(allocator))

    writeCertificate("zone")
    now += 31_000_000_000
    val first = assertNotNull(tls.newHandler(allocator)).engine()

    val written = dir.resolve("zone.crt").readText()
    writeCertificate("zone")
    assertTrue(dir.resolve("zone.crt").setLastModified(System.currentTimeMillis() + 5_000))
    now += 31_000_000_000
    val second = assertNotNull(tls.newHandler(allocator)).engine()

    assertTrue(written != dir.resolve("zone.crt").readText())
    assertTrue(first !== second)
  }

  @Test
  fun `a certificate without its key is a mistake in the configuration`() {
    assertThrows<IllegalArgumentException> {
      SocketTls(SocketServerConfig("127.0.0.1", 0, 30L, emptyList(), tlsCertificate = "zone.crt"))
    }
  }

  private fun refusalOfAnOutdatedClient(socket: Socket): String {
    val hello = EnvelopeProto.Envelope.newBuilder()
      .setAuthentication(AuthenticationProto.Authentication.newBuilder().setToken("x").setProtocolVersion(0))
      .build()
      .toByteArray()
    DataOutputStream(socket.getOutputStream()).apply {
      writeInt(hello.size)
      write(hello)
      flush()
    }

    val input = DataInputStream(socket.getInputStream())
    val length = input.readInt()
    require(length in 1..MAX_ANSWER_BYTES) { "not a game message: length $length" }

    return EnvelopeProto.Envelope.parseFrom(input.readNBytes(length)).disconnected.reason
  }

  private fun withServer(config: SocketServerConfig, block: (InetSocketAddress) -> Unit) {
    val group = NioEventLoopGroup(1)
    try {
      val server: Channel = ServerBootstrap()
        .group(group)
        .channel(NioServerSocketChannel::class.java)
        .childHandler(ZoneChannelInitializer(contextOf(config)))
        .bind("localhost", 0).sync().channel()
      block(server.localAddress() as InetSocketAddress)
    } finally {
      group.shutdownGracefully().sync()
    }
  }

  private fun config(name: String): SocketServerConfig {
    return SocketServerConfig(
      "127.0.0.1", 0, 30L, emptyList(),
      tlsCertificate = dir.resolve("$name.crt").path,
      tlsKey = dir.resolve("$name.key").path,
    )
  }

  private fun contextOf(config: SocketServerConfig): ClientMessageHandlerContext {
    return ClientMessageHandlerContext(
      inbound = LocalClientInbound(ApplicationEventPublisher { }, InlineAccountTasks, HttpTicketService()),
      authProcessor = object : AuthenticationProcessor {
        override fun authenticate(msg: EnvelopeProto.Envelope) = AuthenticationProcessor.AuthenticationFailed
      },
      socketConfig = config,
      channelRegistry = ChannelRegistry(config),
      zoneReadinessService = ZoneReadinessService().apply { markReady() },
      httpTicketService = HttpTicketService(),
      version = "test"
    )
  }

  /** Writes `<name>.crt` and `<name>.key` for localhost with the JDK's keytool, and returns the store to trust them. */
  private fun writeCertificate(name: String): KeyStore {
    val store = dir.resolve("$name.p12")
    store.delete()
    val keytool = File(System.getProperty("java.home"), "bin/keytool").path
    val exit = ProcessBuilder(
      keytool, "-genkeypair", "-alias", "zone", "-keyalg", "EC", "-dname", "CN=localhost",
      "-ext", "san=dns:localhost", "-storetype", "PKCS12", "-keystore", store.path, "-storepass", PASSWORD
    ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
    assertEquals(0, exit)

    val keys = KeyStore.getInstance(store, PASSWORD.toCharArray())
    writePem("$name.crt", "CERTIFICATE", keys.getCertificate("zone").encoded)
    writePem("$name.key", "PRIVATE KEY", keys.getKey("zone", PASSWORD.toCharArray()).encoded)

    // A store that holds the certificate as trusted, not as a key's own.
    return KeyStore.getInstance("PKCS12").apply {
      load(null, null)
      setCertificateEntry("zone", keys.getCertificate("zone"))
    }
  }

  private fun writePem(name: String, type: String, content: ByteArray) {
    val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(content)
    dir.resolve(name).writeText("-----BEGIN $type-----\n$body\n-----END $type-----\n")
  }

  private companion object {
    const val PASSWORD = "changeit"
    const val MAX_ANSWER_BYTES = 4096
  }
}
