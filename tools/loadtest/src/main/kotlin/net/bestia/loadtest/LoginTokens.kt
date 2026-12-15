package net.bestia.loadtest

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Date
import java.util.UUID

/** Mints the token login-server would hand a client, so the test needs no login-server and no passkeys. */
class LoginTokens(secret: String) {

  private val key = Keys.hmacShaKeyFor(secret.toByteArray(StandardCharsets.UTF_8))

  fun forAccount(accountId: Long): String {
    val now = Instant.now()
    return Jwts.builder()
      .id(UUID.randomUUID().toString())
      .subject(accountId.toString())
      .issuer("login")
      .audience().add("zone").and()
      .claim("role", "USER")
      .issuedAt(Date.from(now))
      .expiration(Date.from(now.plusSeconds(TOKEN_SECONDS)))
      .signWith(key)
      .compact()
  }

  private companion object {
    const val TOKEN_SECONDS = 120L
  }
}
