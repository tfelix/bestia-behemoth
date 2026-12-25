package net.bestia.api.bugreport

import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals

class LogScrubberTest {

  @Test
  fun `credentials, emails and addresses are masked`() {
    val log = """
      login as ayla@example.com from 192.168.1.20
      GET /map Authorization: Ticket 3f2c9a1e-8d7b-4c6a-9e5f-1a2b3c4d5e6f
      token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI0MiJ9.c2lnbmF0dXJl
    """.trimIndent()

    assertEquals(
      """
      login as <email> from <ip>
      GET /map Authorization: Ticket <secret>
      token <jwt>
      """.trimIndent(),
      LogScrubber.scrub(log),
    )
  }

  @Test
  fun `a secret glued to other text is masked too`() {
    assertEquals("<jwt>", LogScrubber.scrub("session-eyJhbGciOiJI.eyJzdWIi.c2lnbmF0dXJl"))
    assertEquals("mail=<email>", LogScrubber.scrub("mail=ayla@example.com"))
  }

  /** With a backtracking pattern each of these takes minutes at this size, the largest log a report may carry. */
  @Test
  fun `text made to be slow is scrubbed in no time`() {
    val size = 1024 * 1024
    val hostile = listOf("a", "a.", "eyJ-", "a@", "a@a.", "Bearer ", "1.").map { it.repeat(size / it.length) } +
      ("Bearer" + " ".repeat(size))

    assertTimeoutPreemptively(Duration.ofSeconds(10)) { hostile.forEach(LogScrubber::scrub) }
  }

  @Test
  fun `versions and game text are kept`() {
    val log = "Godot 4.7.1.stable, driver 32.0.15.6094, Ayla hits Wolf for 12"

    assertEquals(log, LogScrubber.scrub(log))
  }
}
