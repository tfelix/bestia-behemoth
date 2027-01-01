package net.bestia.api

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.context.annotation.Import
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.Date
import kotlin.test.assertEquals

/** A service of its own, apart from [ApiScenarioTestBase]: it never reaches a bus it could take replies from. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(ApiTestContainers::class, RecordingPush::class, RecordingGitHub::class)
@ActiveProfiles("test")
@DirtiesContext
class StartWithoutValkeyScenarioTest {

  @Autowired
  lateinit var http: TestRestTemplate

  @Test
  fun `the service starts while Valkey is away and answers that the zone cannot be asked`() {
    val headers = HttpHeaders().apply { setBearerAuth(token()) }

    val world = http.exchange("/v1/web-client/world", HttpMethod.GET, HttpEntity<Void>(headers), String::class.java)

    assertEquals(503, world.statusCode.value())
  }

  /** Minted as login-server mints it. */
  private fun token(): String {
    val key = Keys.hmacShaKeyFor("api-test-web-client-secret-long-enough-for-hmac".toByteArray(StandardCharsets.UTF_8))
    return Jwts.builder()
      .subject("1")
      .issuer("login")
      .audience().add("web-client").and()
      .issuedAt(Date())
      .expiration(Date(System.currentTimeMillis() + 600_000))
      .signWith(key)
      .compact()
  }

  companion object {
    @JvmStatic
    @DynamicPropertySource
    fun bus(registry: DynamicPropertyRegistry) {
      registry.add("bus.host") { "localhost" }
      registry.add("bus.port") { ServerSocket(0).use { it.localPort } }
    }
  }
}
