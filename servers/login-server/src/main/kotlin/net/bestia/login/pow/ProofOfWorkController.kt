package net.bestia.login.pow

import jakarta.servlet.http.HttpServletRequest
import net.bestia.login.ratelimit.ClientNetwork
import net.bestia.login.ratelimit.RateLimiter
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Duration

/** Called by the login page before it starts a ceremony. */
@RestController
@RequestMapping("/api/v1/webauthn")
class ProofOfWorkController(
  private val proofOfWork: ProofOfWorkService,
  private val rateLimiter: RateLimiter
) {

  @GetMapping("/challenge")
  fun challenge(servletRequest: HttpServletRequest): ResponseEntity<*> {
    if (!rateLimiter.tryAcquire("pow-challenge:${ClientNetwork.of(servletRequest)}", REQUESTS_PER_WINDOW, WINDOW)) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).build<Unit>()
    }

    return ResponseEntity.ok(proofOfWork.challenge())
  }

  companion object {
    private const val REQUESTS_PER_WINDOW = 30
    private val WINDOW: Duration = Duration.ofMinutes(1)
  }
}
