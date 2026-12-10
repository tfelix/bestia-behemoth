package net.bestia.api.config

import net.bestia.api.auth.AdminProperties
import net.bestia.api.auth.WebClientProperties
import net.bestia.api.push.PushProperties
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets

/** Refuses to boot outside development with the keys committed for development. */
@Component
class ApiDeploymentGuard(
  webClient: WebClientProperties,
  push: PushProperties,
  admin: AdminProperties,
  environment: Environment,
) {

  init {
    if (!environment.acceptsProfiles(Profiles.of("dev", "test"))) {
      check(webClient.jwtSecret != DEV_WEB_CLIENT_SECRET) {
        "web-client.jwt-secret is the committed development secret; set WEB_CLIENT_JWT_SECRET"
      }
      check(webClient.jwtSecret.toByteArray(StandardCharsets.UTF_8).size >= MIN_SECRET_BYTES) {
        "web-client.jwt-secret must be at least $MIN_SECRET_BYTES bytes"
      }
      check(push.vapidPublicKey != DEV_VAPID_PUBLIC_KEY) {
        "push.vapid-public-key is the committed development key; set PUSH_VAPID_PUBLIC_KEY and PUSH_VAPID_PRIVATE_KEY"
      }
      check(admin.token.isNullOrBlank() || admin.token.length >= MIN_SECRET_BYTES) {
        "admin.token must be at least $MIN_SECRET_BYTES characters, or unset to turn the admin API off"
      }
    }
  }

  companion object {
    const val DEV_WEB_CLIENT_SECRET = "dev-web-client-secret-shared-with-api-server"
    const val DEV_VAPID_PUBLIC_KEY = "BPC8EVmzvqSQvPRBDi7FjAQqyAJGZsxH9jKT16aTDbUK79Vg4h1rwiPXhadB5_X6i1fOj0--Na1QGZJdQgNlfko"

    /** HMAC-SHA256 needs a key at least as long as its output. */
    private const val MIN_SECRET_BYTES = 32
  }
}
