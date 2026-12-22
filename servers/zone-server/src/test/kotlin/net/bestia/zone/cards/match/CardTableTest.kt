package net.bestia.zone.cards.match

import com.fasterxml.jackson.databind.node.TextNode
import net.bestia.zone.cards.CardsConfig
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Needs the module from `bestiarium/crates/table/build.sh`, copied in by processResources. Without it the tests are skipped
 * on a developer's machine. CI builds the module first and must not skip.
 */
class CardTableTest {

  private lateinit var table: CardTable

  @BeforeEach
  fun loadModule() {
    val loaded = CardTableLoader(CardsConfig()).table
    assumeTrue(loaded != null || RUNS_IN_CI, "run bestiarium/crates/table/build.sh first")
    table = assertNotNull(loaded)
  }

  @Test
  fun `the module deals the First Hunt rules`() {
    val rules = table.rules()

    assertEquals("First Hunt", rules.name)
    assertEquals(382, rules.cardIds.size)
  }

  @Test
  fun `a deck check names each problem`() {
    assertEquals(emptyList(), table.deckProblems(deck(FIRE_SPRING, listOf(7))))
    assertEquals(
      listOf(DeckProblem.TooFewCards(cards = 59, min = 60)),
      table.deckProblems(List(59) { FIRE_SPRING }),
    )
    assertEquals(
      listOf(DeckProblem.TooManyCopies(card = 7, copies = 5, max = 4), DeckProblem.UnknownCard(card = 9999)),
      table.deckProblems(deck(FIRE_SPRING, listOf(7)).drop(2) + 7 + 9999),
    )
  }

  @Test
  fun `each master sees the own hand and the other one may concede`() {
    val opened = assertIs<CardVerdict.Running>(open(matchId = 1))
    val awaited = opened.awaited
    val waiting = CardSeat.entries.single { it != awaited }

    val view = table.view(1, awaited, START)
    assertEquals(START_HAND, view["hand"].size())
    assertEquals(awaited.engineName, view["seat"].asText())

    val kept = table.act(1, awaited, TextNode("keep"), START)
    assertNull(kept.refusal)
    assertEquals("keep", table.view(1, waiting, START)["moves"][0]["action"].asText())

    val conceded = table.act(1, waiting, TextNode("concede"), START)
    assertEquals(CardVerdict.Won(awaited, byTimeout = false), conceded.verdict)
    table.close(1)
    assertThrows<CardTable.Failure> { table.verdict(1, START) }
  }

  @Test
  fun `an action out of turn is refused and a silent master times out`() {
    val awaited = assertIs<CardVerdict.Running>(open(matchId = 2)).awaited
    val waiting = CardSeat.entries.single { it != awaited }

    val outOfTurn = table.act(2, waiting, TextNode("pass"), START)
    assertEquals("not_your_move", outOfTurn.refusal?.asText())

    assertEquals(CardVerdict.Won(waiting, byTimeout = true), table.verdict(2, START + BANK_MS))
  }

  @Test
  fun `a match id is used once`() {
    open(matchId = 3)
    assertThrows<CardTable.Failure> { open(matchId = 3) }
  }

  private fun open(matchId: Long): CardVerdict {
    val fire = deck(FIRE_SPRING, listOf(7, 8, 9, 10, 14, 74, 76, 78))
    val earth = deck(EARTH_SPRING, listOf(26, 27, 28, 29, 31, 34, 141, 142))
    return table.open(matchId, listOf(fire, earth), ByteArray(32) { 7 }, CardTable.Clock(BANK_MS, 5_000), START)
  }

  /** Four copies of each card, filled up to 60 with the wellspring. */
  private fun deck(wellspring: Int, cards: List<Int>): List<Int> {
    return List(DECK_SIZE - 4 * cards.size) { wellspring } + cards.flatMap { card -> List(4) { card } }
  }

  private companion object {
    val RUNS_IN_CI = System.getenv("CI") != null
    const val FIRE_SPRING = 1
    const val EARTH_SPRING = 3
    const val DECK_SIZE = 60
    const val START_HAND = 7
    const val START = 1_000L
    const val BANK_MS = 60_000L
  }
}
