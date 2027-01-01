package net.bestia.login.gamelogin

import io.mockk.every
import io.mockk.mockk
import net.bestia.login.ratelimit.RateLimiter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest

class WebClientLoginControllerTest {

  private val loginGrants = mockk<LoginGrants>()
  private val sut = WebClientLoginController(
    loginSessionService = mockk(),
    loginGrants = loginGrants,
    refreshTokenService = mockk(),
    jwtService = mockk(),
    gameLoginConfig = GameLoginConfig(publicBaseUrl = "http://localhost"),
    webClientConfig = WebClientLoginConfig(),
    rateLimiter = RateLimiter(),
    metrics = mockk(relaxed = true),
  )

  @ParameterizedTest
  @EnumSource(GameLoginReason::class, names = ["REFRESH_REFUSED", "BANNED"])
  fun `a refused refresh token takes its cookie with it`(reason: GameLoginReason) {
    val refused = refreshRefusedFor(reason)

    assertTrue(refused.statusCode.value() in setOf(401, 403))
    assertTrue(refused.headers.getFirst(HttpHeaders.SET_COOKIE)!!.contains("Max-Age=0"))
  }

  @Test
  fun `a refresh that has to wait keeps the cookie`() {
    val refused = refreshRefusedFor(GameLoginReason.WORLD_REBIRTH)

    assertEquals(503, refused.statusCode.value())
    assertNull(refused.headers.getFirst(HttpHeaders.SET_COOKIE))
  }

  private fun refreshRefusedFor(reason: GameLoginReason): ResponseEntity<*> {
    every { loginGrants.refresh("token", LoginClient.WEB_CLIENT) } throws GameLoginException(reason, "refused")

    return sut.refresh("token", MockHttpServletRequest())
  }
}
