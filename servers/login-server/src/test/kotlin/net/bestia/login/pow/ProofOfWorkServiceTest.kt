package net.bestia.login.pow

import com.fasterxml.jackson.databind.ObjectMapper
import net.bestia.login.metrics.LoginMetrics
import org.altcha.altcha.v1.Altcha
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Base64

class ProofOfWorkServiceTest {

  private val mapper = ObjectMapper()
  private val config = ProofOfWorkConfig(
    hmacKey = "test-proof-of-work-key-long-enough-for-hmac",
    baseDifficulty = 10,
    maxDifficulty = 100,
    calmCeremoniesPerMinute = 2,
    challengeTtlSeconds = 60
  )
  private val service = ProofOfWorkService(config, mapper, LoginMetrics())
  private val start: Instant = Instant.parse("2026-12-15T12:00:00Z")

  @Test
  fun `a solved challenge is accepted once`() {
    val solution = solve(service.challenge(start))

    assertEquals(ProofOfWorkResult.OK, service.verify(solution, start))
    assertEquals(ProofOfWorkResult.REPLAYED, service.verify(solution, start))
  }

  @Test
  fun `a missing, malformed or forged solution is refused`() {
    val challenge = service.challenge(start)

    assertEquals(ProofOfWorkResult.MISSING, service.verify(null, start))
    assertEquals(ProofOfWorkResult.INVALID, service.verify("not base64 json", start))
    assertEquals(ProofOfWorkResult.INVALID, service.verify(encode(challenge, number = -1), start))
  }

  @Test
  fun `a solution is refused after its challenge expired`() {
    val solution = solve(service.challenge(start))

    assertEquals(ProofOfWorkResult.EXPIRED, service.verify(solution, start.plusSeconds(61)))
  }

  @Test
  fun `the difficulty follows the load of all addresses and stops at the ceiling`() {
    assertEquals(10, service.currentDifficulty(start))

    acceptCeremonies(10)
    assertEquals(50, service.currentDifficulty(start))

    acceptCeremonies(20)
    assertEquals(100, service.currentDifficulty(start))
  }

  @Test
  fun `the difficulty falls back once the load has passed`() {
    acceptCeremonies(10)

    assertEquals(10, service.currentDifficulty(start.plusSeconds(61)))
  }

  @Test
  fun `a challenge solved while calm is refused under load`() {
    val stockpiled = solve(service.challenge(start))

    acceptCeremonies(10)

    assertEquals(ProofOfWorkResult.TOO_EASY, service.verify(stockpiled, start))
  }

  private fun acceptCeremonies(count: Int) {
    repeat(count) {
      assertEquals(ProofOfWorkResult.OK, service.verify(solve(service.challenge(start)), start))
    }
  }

  private fun solve(challenge: Altcha.Challenge): String {
    val solution = Altcha.solveChallenge(
      challenge.challenge(),
      challenge.salt(),
      Altcha.Algorithm.SHA256,
      challenge.maxnumber(),
      0
    )

    return encode(challenge, solution.number().toLong())
  }

  private fun encode(challenge: Altcha.Challenge, number: Long): String {
    val payload = mapOf(
      "algorithm" to challenge.algorithm(),
      "challenge" to challenge.challenge(),
      "number" to number,
      "salt" to challenge.salt(),
      "signature" to challenge.signature()
    )

    return Base64.getEncoder().encodeToString(mapper.writeValueAsBytes(payload))
  }
}
