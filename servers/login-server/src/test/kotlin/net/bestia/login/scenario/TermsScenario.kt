package net.bestia.login.scenario

import net.bestia.login.terms.TermsOfUse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TermsScenario : BasePasskeyScenario() {

  @Test
  fun `the terms are readable without a login session`() {
    val page = openLoginPage("/terms")

    assertEquals(200, page.statusCode.value())
    assertTrue(page.body!!.contains("Version <span>${TermsOfUse.VERSION}</span>"))
  }
}
