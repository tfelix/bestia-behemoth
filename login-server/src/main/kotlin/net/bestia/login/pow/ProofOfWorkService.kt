package net.bestia.login.pow

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import net.bestia.login.metrics.LoginMetrics
import org.altcha.altcha.v1.Altcha
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Issues and checks ALTCHA challenges. Everything runs here: no third party sees a player.
 *
 * The difficulty follows the started ceremonies of all addresses together. The per-address rate limiter cannot see
 * a flood spread over thousands of addresses, but this can, and it makes each of those requests cost more.
 * Only accepted solutions count, so raising the difficulty for everyone costs an attacker real work too.
 *
 * Like the rate limiter, the state is per instance: the login server runs as one process.
 */
@Component
class ProofOfWorkService(
  private val config: ProofOfWorkConfig,
  private val objectMapper: ObjectMapper,
  private val metrics: LoginMetrics
) {

  private val acceptedCeremonies = MinuteRate()

  /** Signatures of spent challenges, until they expire: one solution starts one ceremony. */
  private val spent = ConcurrentHashMap<String, Long>()

  init {
    metrics.proofOfWorkDifficulty { currentDifficulty() }
  }

  fun currentDifficulty(now: Instant = Instant.now()): Long {
    val load = acceptedCeremonies.perMinute(now).toDouble() / config.calmCeremoniesPerMinute
    val scaled = (config.baseDifficulty * load.coerceAtLeast(1.0)).toLong()

    return scaled.coerceAtMost(config.maxDifficulty)
  }

  fun challenge(now: Instant = Instant.now()): Altcha.Challenge {
    val difficulty = currentDifficulty(now)

    // Both parameters end up in the salt, which the signature covers, so a client cannot change them.
    return Altcha.createChallenge(
      Altcha.ChallengeOptions()
        .hmacKey(config.hmacKey)
        .maxNumber(difficulty)
        .secureRandomNumber(true)
        .param(DIFFICULTY_PARAM, difficulty.toString())
        .expires(now.epochSecond + config.challengeTtlSeconds)
    )
  }

  /** [encodedSolution] is the base64 JSON payload the ALTCHA widget format defines. */
  fun verify(encodedSolution: String?, now: Instant = Instant.now()): ProofOfWorkResult {
    val result = check(encodedSolution, now)

    metrics.proofOfWork(result)
    if (result == ProofOfWorkResult.OK) {
      acceptedCeremonies.record(now)
    }

    return result
  }

  @Scheduled(fixedDelayString = "PT1M")
  fun sweepSpent() {
    metrics.sweep(LoginMetrics.SweepJob.PROOF_OF_WORK) { sweep() }
  }

  /** Answers how many spent signatures it forgot. */
  fun sweep(now: Instant = Instant.now()): Int {
    val before = spent.size
    spent.entries.removeIf { it.value < now.epochSecond }

    return maxOf(0, before - spent.size)
  }

  private fun check(encodedSolution: String?, now: Instant): ProofOfWorkResult {
    if (encodedSolution.isNullOrBlank()) {
      return ProofOfWorkResult.MISSING
    }

    val solution = parse(encodedSolution) ?: return ProofOfWorkResult.INVALID
    if (!isSigned(solution)) {
      return ProofOfWorkResult.INVALID
    }

    val params = Altcha.extractParams(solution.salt())
    val expires = params[EXPIRES_PARAM]?.toLongOrNull() ?: return ProofOfWorkResult.INVALID
    val difficulty = params[DIFFICULTY_PARAM]?.toLongOrNull() ?: return ProofOfWorkResult.INVALID

    return when {
      now.epochSecond > expires -> ProofOfWorkResult.EXPIRED
      difficulty * STALE_DIFFICULTY_FACTOR < currentDifficulty(now) -> ProofOfWorkResult.TOO_EASY
      spent.putIfAbsent(solution.signature(), expires) != null -> ProofOfWorkResult.REPLAYED
      else -> ProofOfWorkResult.OK
    }
  }

  private fun isSigned(solution: Altcha.Payload): Boolean {
    return try {
      Altcha.verifySolution(solution, config.hmacKey, false)
    } catch (e: Exception) {
      false
    }
  }

  private fun parse(encodedSolution: String): Altcha.Payload? {
    val json = try {
      objectMapper.readTree(Base64.getDecoder().decode(encodedSolution))
    } catch (e: Exception) {
      return null
    }

    val number = json?.get("number")?.takeIf { it.canConvertToLong() } ?: return null

    return Altcha.Payload(
      json.text("algorithm") ?: return null,
      json.text("challenge") ?: return null,
      number.asLong(),
      json.text("salt") ?: return null,
      json.text("signature") ?: return null
    )
  }

  private fun JsonNode.text(field: String): String? {
    return get(field)?.takeIf { it.isTextual }?.asText()
  }

  companion object {
    private const val DIFFICULTY_PARAM = "difficulty"
    private const val EXPIRES_PARAM = "expires"

    /**
     * How much easier than today's challenge a solved one may be. Leaves room for a player who solved just before a
     * rise, but not for a stockpile solved during a calm hour.
     */
    private const val STALE_DIFFICULTY_FACTOR = 4
  }
}
