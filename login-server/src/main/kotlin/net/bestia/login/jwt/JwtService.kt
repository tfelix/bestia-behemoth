package net.bestia.login.jwt

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import net.bestia.account.Role
import net.bestia.internal.WebClientTokens
import net.bestia.login.metrics.LoginMetrics
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey

@Service
class JwtService(
  private val jwtConfig: JwtConfig,
  private val metrics: LoginMetrics = LoginMetrics()
) {

  fun createLoginToken(
    accountId: Long,
    role: Role
  ): String {
    val now = Date()
    val expirationDate = LocalDateTime.now().plusMinutes(jwtConfig.loginTokenMinutes)
    val expiration = Date.from(
      expirationDate.atZone(ZoneId.systemDefault()).toInstant()
    )

    metrics.tokenIssued(LoginMetrics.TokenType.ZONE)

    val jwt = Jwts.builder()
      // The zone accepts each token once, by this id.
      .id(UUID.randomUUID().toString())
      .subject(accountId.toString())
      .issuer("login")
      .audience().add("zone").and()
      .claim("role", role.name)
      .issuedAt(now)
      .expiration(expiration)
      .signWith(secretKey)
      .compact()

    return jwt
  }

  /** Lets the web client call the api-server as [accountId]. Signed with the web client key, not [secretKey]. */
  fun createWebClientToken(accountId: Long): String {
    val now = Date()
    metrics.tokenIssued(LoginMetrics.TokenType.WEB_CLIENT)

    return Jwts.builder()
      .id(UUID.randomUUID().toString())
      .subject(accountId.toString())
      .issuer(WebClientTokens.ISSUER)
      .audience().add(WebClientTokens.AUDIENCE).and()
      .issuedAt(now)
      .expiration(Date(now.time + webClientTokenMillis))
      .signWith(webClientKey)
      .compact()
  }

  val webClientTokenMillis: Long
    get() {
      return jwtConfig.webClientTokenMinutes * SECONDS_PER_MINUTE * MILLIS_PER_SECOND
    }

  private val secretKey: SecretKey by lazy {
    Keys.hmacShaKeyFor(jwtConfig.secret.toByteArray(StandardCharsets.UTF_8))
  }

  private val webClientKey: SecretKey by lazy {
    Keys.hmacShaKeyFor(jwtConfig.webClientSecret.toByteArray(StandardCharsets.UTF_8))
  }

  private companion object {
    const val ISSUER = "login"
    const val SECONDS_PER_MINUTE = 60L
    const val MILLIS_PER_SECOND = 1000L
  }
}
