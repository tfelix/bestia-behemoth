package net.bestia.login.config

import net.bestia.account.Role
import net.bestia.login.account.AccountConfig
import net.bestia.login.gamelogin.WebClientLoginConfig
import net.bestia.login.jwt.JwtConfig
import net.bestia.login.pow.ProofOfWorkConfig
import net.bestia.login.webauthn.WebAuthnConfig
import net.bestia.login.zone.BusConfig
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets

/**
 * Refuses to boot a deployment with settings that are only safe on a developer's own machine. Checked at
 * startup rather than on first use, so a misconfigured server never takes a single request.
 */
@Component
class LoginDeploymentGuard(
  accountConfig: AccountConfig,
  jwtConfig: JwtConfig,
  webAuthnConfig: WebAuthnConfig,
  webClientLoginConfig: WebClientLoginConfig,
  busConfig: BusConfig,
  proofOfWorkConfig: ProofOfWorkConfig,
  environment: Environment
) {

  init {
    if (!environment.acceptsProfiles(Profiles.of("dev", "test"))) {
      check(accountConfig.signUpRole == Role.USER) {
        "account.sign-up-role ${accountConfig.signUpRole} would hand elevated rights to everyone who registers"
      }
      check(jwtConfig.secret != DEV_SECRET) { "jwt.secret is the committed development secret; set JWT_SECRET" }
      check(jwtConfig.secret.toByteArray(StandardCharsets.UTF_8).size >= MIN_SECRET_BYTES) {
        "jwt.secret must be at least $MIN_SECRET_BYTES bytes"
      }
      check(!webAuthnConfig.allowOriginPort) { "webauthn.allow-origin-port is only correct for local development" }
      check(busConfig.password != DEV_BUS_PASSWORD) { "bus.password is the committed development password" }
      check(proofOfWorkConfig.hmacKey != DEV_PROOF_OF_WORK_KEY) {
        "proof-of-work.hmac-key is the committed development key; set PROOF_OF_WORK_HMAC_KEY"
      }
      check(proofOfWorkConfig.hmacKey.toByteArray(StandardCharsets.UTF_8).size >= MIN_SECRET_BYTES) {
        "proof-of-work.hmac-key must be at least $MIN_SECRET_BYTES bytes"
      }
      if (webClientLoginConfig.redirectUris.isNotEmpty()) {
        check(jwtConfig.webClientSecret != DEV_WEB_CLIENT_SECRET) {
          "jwt.web-client-secret is the committed development secret; set JWT_WEB_CLIENT_SECRET"
        }
        check(jwtConfig.webClientSecret.toByteArray(StandardCharsets.UTF_8).size >= MIN_SECRET_BYTES) {
          "jwt.web-client-secret must be at least $MIN_SECRET_BYTES bytes"
        }
        check(jwtConfig.webClientSecret != jwtConfig.secret) {
          "jwt.web-client-secret must differ from jwt.secret, or the api-server could mint zone tokens"
        }
      }
    }
  }

  companion object {
    const val DEV_SECRET = "your-secret-key-here-change-in-production"
    const val DEV_WEB_CLIENT_SECRET = "dev-web-client-secret-shared-with-api-server"
    const val DEV_BUS_PASSWORD = "login-dev-password"
    const val DEV_PROOF_OF_WORK_KEY = "dev-proof-of-work-key-public-and-committed"

    /** HMAC-SHA256 needs a key at least as long as its output. */
    private const val MIN_SECRET_BYTES = 32
  }
}
