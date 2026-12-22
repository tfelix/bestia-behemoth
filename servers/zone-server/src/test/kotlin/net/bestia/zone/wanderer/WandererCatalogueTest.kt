package net.bestia.zone.wanderer

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WandererCatalogueTest {

  @Test
  fun `the shipped file loads with the professor`() {
    val sut = WandererCatalogue().also { it.load() }

    val company = sut.company("professor")!!
    assertEquals(listOf("professor"), company.members)
    assertTrue(company.agenda.any { it.isShow })
    assertTrue(sut.character("professor")!!.mortal)
  }

  @Test
  fun `a company with somebody nobody wrote is refused`() {
    assertRefused("travels with unknown ghost", yaml(members = "[ghost]"))
  }

  @Test
  fun `a character without a line it needs is refused`() {
    assertRefused("needs exactly the lines", yaml(lines = "{ GREETING: 1 }"))
  }

  @Test
  fun `a riddle whose right answer is not among its answers is refused`() {
    assertRefused("says number 4 is right", yaml(riddles = "[{ id: ODD, answers: 3, right: 4 }]"))
  }

  @Test
  fun `a company faster than a body is refused`() {
    assertRefused("tiles a second", yaml(pace = 9.0))
  }

  private fun assertRefused(message: String, yaml: String) {
    val failure = assertThrows<IllegalArgumentException> { WandererCatalogue().load(yaml.byteInputStream()) }
    assertTrue(message in failure.message!!, failure.message)
  }

  private fun yaml(
    members: String = "[tramp]",
    lines: String = "{ GREETING: 1, WELCOME_BACK: 1, ON_ROAD: 1, HEADING: 1, GOODBYE: 1 }",
    riddles: String = "[]",
    pace: Double = 2.0,
  ): String {
    return """
      characters:
        - { id: tramp, name: Tramp, mortal: true, level: 1, lines: $lines, riddles: $riddles }
      companies:
        - id: tramps
          members: $members
          pace: $pace
          agenda:
            - { activities: [TELL_STORIES], tiers: [CITY], min-stay-hours: 1, max-stay-hours: 2 }
    """.trimIndent()
  }
}
