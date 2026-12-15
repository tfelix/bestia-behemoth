package net.bestia.login.config

import net.bestia.account.Role
import net.bestia.login.account.AccountConfig
import net.bestia.login.gamelogin.WebClientLoginConfig
import net.bestia.login.jwt.JwtConfig
import net.bestia.login.pow.ProofOfWorkConfig
import net.bestia.login.webauthn.WebAuthnConfig
import net.bestia.login.zone.BusConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import org.springframework.mock.env.MockEnvironment

/**
 * Settings that are only safe on a developer's own machine refuse to boot anywhere else.
 */
class LoginDeploymentGuardTest {

  @Test
  fun `a raised sign-up role is refused outside development`() {
    assertThrows<IllegalStateException> { guard(signUpRole = Role.SUPER_GM) }
  }

  @Test
  fun `the development secret and a short secret are refused outside development`() {
    assertThrows<IllegalStateException> { guard(secret = DEV_SECRET) }
    assertThrows<IllegalStateException> { guard(secret = "too-short") }
  }

  @Test
  fun `relaxed origin ports are refused outside development`() {
    assertThrows<IllegalStateException> { guard(allowOriginPort = true) }
  }

  @Test
  fun `the development bus password is refused outside development`() {
    assertThrows<IllegalStateException> { guard(busPassword = LoginDeploymentGuard.DEV_BUS_PASSWORD) }
  }

  @Test
  fun `the development proof-of-work key and a short key are refused outside development`() {
    assertThrows<IllegalStateException> { guard(proofOfWorkKey = LoginDeploymentGuard.DEV_PROOF_OF_WORK_KEY) }
    assertThrows<IllegalStateException> { guard(proofOfWorkKey = "too-short") }
  }

  @Test
  fun `development settings are accepted under the dev profile`() {
    assertDoesNotThrow {
      guard(
        signUpRole = Role.SUPER_GM,
        secret = DEV_SECRET,
        allowOriginPort = true,
        busPassword = LoginDeploymentGuard.DEV_BUS_PASSWORD,
        proofOfWorkKey = LoginDeploymentGuard.DEV_PROOF_OF_WORK_KEY,
        profile = "dev",
      )
    }
  }

  @Test
  fun `a deployment configuration is accepted`() {
    assertDoesNotThrow { guard() }
    assertDoesNotThrow { guard(webClientSecret = "another-secret-only-the-api-server-holds") }
  }

  /** The api-server holds the web client key; if it were the zone's, it could mint zone tokens. */
  @Test
  fun `with web client login on, its key must be its own and not the development one`() {
    assertThrows<IllegalStateException> { guard(webClientSecret = LoginDeploymentGuard.DEV_WEB_CLIENT_SECRET) }
    assertThrows<IllegalStateException> { guard(webClientSecret = "too-short") }
    assertThrows<IllegalStateException> { guard(webClientSecret = "a-deployment-secret-nobody-has-seen-before") }
  }

  private fun guard(
    signUpRole: Role = Role.USER,
    secret: String = "a-deployment-secret-nobody-has-seen-before",
    allowOriginPort: Boolean = false,
    profile: String? = null,
    webClientSecret: String? = null,
    busPassword: String = "a-deployment-password",
    proofOfWorkKey: String = "a-proof-of-work-key-nobody-has-seen-before",
  ): LoginDeploymentGuard {
    val webClient = webClientSecret?.let { WebClientLoginConfig(redirectUris = listOf("https://app.bestia.game/auth/callback")) }

    return LoginDeploymentGuard(
      AccountConfig(signUpRole),
      JwtConfig(secret = secret, loginTokenMinutes = 2, webClientSecret = webClientSecret.orEmpty()),
      WebAuthnConfig(
        rpId = "bestia.game",
        rpName = "Bestia",
        origins = listOf("https://auth.bestia.game"),
        allowOriginPort = allowOriginPort
      ),
      webClient ?: WebClientLoginConfig(),
      BusConfig(host = "valkey", username = "login", password = busPassword),
      ProofOfWorkConfig(hmacKey = proofOfWorkKey),
      MockEnvironment().apply { profile?.let { setActiveProfiles(it) } }
    )
  }

  private companion object {
    const val DEV_SECRET = "your-secret-key-here-change-in-production"
  }
}
