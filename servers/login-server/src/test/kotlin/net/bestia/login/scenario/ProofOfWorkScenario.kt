package net.bestia.login.scenario

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ProofOfWorkScenario : BasePasskeyScenario() {

  @Test
  fun `a sign-in cannot start without a solved challenge`() {
    val session = start()

    val response = rawPost(
      "/api/v1/webauthn/assert/options",
      mapOf("session_id" to session.sessionId, "altcha" to null),
      session.cookie
    )

    assertEquals(400, response.statusCode.value())
    assertEquals("proof_of_work", mapper.readTree(response.body).get("error").asText())
  }

  @Test
  fun `a solved challenge starts one ceremony, not two`() {
    val session = start()
    val body = mapOf("session_id" to session.sessionId, "altcha" to solveProofOfWork())

    assertEquals(200, rawPost("/api/v1/webauthn/assert/options", body, session.cookie).statusCode.value())
    assertEquals(400, rawPost("/api/v1/webauthn/assert/options", body, session.cookie).statusCode.value())
  }

  @Test
  fun `a registration cannot start without a solved challenge`() {
    val session = start()

    val response = rawPost(
      "/api/v1/webauthn/register/options",
      mapOf("session_id" to session.sessionId, "display_name" to uniqueDisplayName(), "altcha" to "forged"),
      session.cookie
    )

    assertEquals(400, response.statusCode.value())
    assertEquals("proof_of_work", mapper.readTree(response.body).get("error").asText())
  }
}
