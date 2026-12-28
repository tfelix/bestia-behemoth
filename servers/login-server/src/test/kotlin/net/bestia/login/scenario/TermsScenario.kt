package net.bestia.login.scenario

import net.bestia.login.terms.TermsOfUse
import net.bestia.login.webauthn.VirtualAuthenticator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Nobody gets an account without agreeing to the current terms, whichever client they come from. */
class TermsScenario : BasePasskeyScenario() {

  @Test
  fun `a sign-up without agreeing to the terms is refused`() {
    val session = start()

    assertTermsRefused(session, signUpBody(session) - "accepted_terms_version")
  }

  @Test
  fun `a sign-up that agreed to older terms is refused`() {
    val session = start()

    assertTermsRefused(session, signUpBody(session) + ("accepted_terms_version" to "2000-01-01"))
  }

  @Test
  fun `a new account remembers the terms it agreed to`() {
    val displayName = uniqueDisplayName()

    register(VirtualAuthenticator(), displayName)

    val accepted = jdbc.queryForObject(
      "SELECT accepted_terms_version FROM account WHERE display_name = ?",
      String::class.java,
      displayName
    )
    assertEquals(TermsOfUse.VERSION, accepted)
  }

  @Test
  fun `the terms are readable without a login session`() {
    val page = openLoginPage("/terms")

    assertEquals(200, page.statusCode.value())
    assertTrue(page.body!!.contains("Version <span>${TermsOfUse.VERSION}</span>"))
  }

  private fun assertTermsRefused(session: StartedSession, body: Map<String, String>) {
    val response = rawPost("/api/v1/webauthn/register/options", body, session.cookie)

    assertEquals(400, response.statusCode.value())
    assertEquals("terms_not_accepted", mapper.readTree(response.body).get("error").asText())
  }
}
