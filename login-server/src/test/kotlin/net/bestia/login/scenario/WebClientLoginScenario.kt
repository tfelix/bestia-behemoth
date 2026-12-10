package net.bestia.login.scenario

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import net.bestia.login.jwt.JwtConfig
import net.bestia.login.webauthn.VirtualAuthenticator
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import java.nio.charset.StandardCharsets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * The web client's login: the game's ceremony, redirected to an allowlisted page, ending in a web client token
 * and a refresh cookie. Nothing a web client login hands out may be turned into a zone token, and nothing the game
 * holds may be turned into a web client session.
 */
class WebClientLoginScenario : BasePasskeyScenario() {

  @Autowired
  private lateinit var jwt: JwtConfig

  @Test
  fun `a web client login ends in a web client token and an httpOnly refresh cookie`() {
    val completed = register(VirtualAuthenticator(), session = startWebClient())

    val response = webClientExchange(completed.code, completed.verifier)

    assertEquals(200, response.statusCode.value(), "exchange returned ${response.body}")
    val body = mapper.readTree(response.body)
    assertEquals(body.get("account_id").asLong(), webClientAccountOf(body.get("access_token").asText()))

    val cookie = refreshCookieOf(response)
    assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict")) { cookie }
    assertTrue(cookie.contains("Path=/api/v1/auth/web-client")) { cookie }
  }

  @Test
  fun `the refresh cookie rotates and keeps yielding web client tokens`() {
    val completed = register(VirtualAuthenticator(), session = startWebClient())
    val first = refreshCookieOf(webClientExchange(completed.code, completed.verifier)).substringBefore(';')

    val refreshed = rawPost("/api/v1/auth/web-client/refresh", emptyMap<String, String>(), first)

    assertEquals(200, refreshed.statusCode.value(), "refresh returned ${refreshed.body}")
    assertNotEquals(first, refreshCookieOf(refreshed).substringBefore(';'))
    assertEquals(401, rawPost("/api/v1/auth/web-client/refresh", emptyMap<String, String>(), first).statusCode.value())
  }

  @Test
  fun `a web client code is refused by the game's exchange`() {
    val completed = register(VirtualAuthenticator(), session = startWebClient())

    assertEquals(400, rawExchange(completed.code, completed.verifier).statusCode.value())
  }

  @Test
  fun `a game code is refused by the web client exchange`() {
    val completed = register(VirtualAuthenticator())

    assertEquals(401, webClientExchange(completed.code, completed.verifier).statusCode.value())
  }

  @Test
  fun `a web client refresh token cannot resume the game, and survives being tried`() {
    val completed = register(VirtualAuthenticator(), session = startWebClient())
    val cookie = refreshCookieOf(webClientExchange(completed.code, completed.verifier)).substringBefore(';')
    val raw = cookie.substringAfter('=')

    assertEquals(400, rawRefresh(raw).statusCode.value())
    assertEquals(200, rawPost("/api/v1/auth/web-client/refresh", emptyMap<String, String>(), cookie).statusCode.value())
  }

  @Test
  fun `a redirect off the allowlist is refused`() {
    val response = rawPost(
      "/api/v1/auth/web-client/start",
      startBody("http://localhost:5173/somewhere-else", "state-that-is-long-enough"),
    )

    assertEquals(400, response.statusCode.value())
  }

  @Test
  fun `signing out ends the refresh cookie`() {
    val completed = register(VirtualAuthenticator(), session = startWebClient())
    val cookie = refreshCookieOf(webClientExchange(completed.code, completed.verifier)).substringBefore(';')

    val logout = rawPost("/api/v1/auth/web-client/logout", emptyMap<String, String>(), cookie)

    assertEquals(204, logout.statusCode.value())
    assertTrue(refreshCookieOf(logout).contains("Max-Age=0"))
    assertEquals(401, rawPost("/api/v1/auth/web-client/refresh", emptyMap<String, String>(), cookie).statusCode.value())
  }

  private fun startWebClient(): StartedSession {
    return start(path = "/api/v1/auth/web-client/start", redirectUri = WEB_CLIENT_CALLBACK)
  }

  private fun webClientExchange(code: String, verifier: String): ResponseEntity<String> {
    return rawPost("/api/v1/auth/web-client/exchange", mapOf("code" to code, "code_verifier" to verifier))
  }

  private fun refreshCookieOf(response: ResponseEntity<String>): String {
    return response.headers[HttpHeaders.SET_COOKIE]?.firstOrNull { it.startsWith("bestia_web_client_refresh=") }
      ?: fail("no refresh cookie in ${response.headers}")
  }

  /** Verified as the api-server verifies it: the web client key, and exactly the web client audience. */
  private fun webClientAccountOf(token: String): Long {
    val key = Keys.hmacShaKeyFor(jwt.webClientSecret.toByteArray(StandardCharsets.UTF_8))
    val claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).payload

    assertEquals("login", claims.issuer)
    assertEquals(setOf("web-client"), claims.audience)
    return claims.subject.toLong()
  }

  private companion object {
    const val WEB_CLIENT_CALLBACK = "http://localhost:5173/auth/callback"
  }
}
