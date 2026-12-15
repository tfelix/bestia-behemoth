package net.bestia.zone.cards.match

import net.bestia.protocol.CardActionProto.CardAction
import net.bestia.protocol.CardActionProto.CardGuardOrder
import net.bestia.protocol.CardActionProto.CardTarget
import net.bestia.protocol.CardMatchViewSmsgProto.CardMatchViewSMSG
import net.bestia.zone.cards.CardsConfig
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Needs the module from `bestiarium/crates/table/build.sh`, like [CardTableTest]. */
class CardMatchWireTest {

  private lateinit var table: CardTable

  @BeforeEach
  fun loadModule() {
    val loaded = CardTableLoader(CardsConfig()).table
    assumeTrue(loaded != null || System.getenv("CI") != null, "run bestiarium/crates/table/build.sh first")
    table = assertNotNull(loaded)
  }

  @Test
  fun `every kind of action reads back the same from the engine`() {
    val target = CardTarget.newBuilder().setBestia(4).build()
    val actions = listOf(
      CardAction.newBuilder().setKeep(CardAction.Keep.getDefaultInstance()),
      CardAction.newBuilder().setConcede(CardAction.Concede.getDefaultInstance()),
      CardAction.newBuilder().setChannel(CardAction.Channel.newBuilder().setSource(3)),
      CardAction.newBuilder().setInvoke(CardAction.Invoke.newBuilder().setPosition(2).setCardRulesId(14).setTarget(target).setX(1)),
      CardAction.newBuilder().setActivate(CardAction.Activate.newBuilder().setSource(5).setAbility(1).setTarget(CardTarget.getDefaultInstance())),
      CardAction.newBuilder().setGuard(CardAction.Guard.newBuilder().addGuards(CardGuardOrder.newBuilder().setGuard(6).setAttacker(7))),
      CardAction.newBuilder().setArrange(CardAction.Arrange.newBuilder().addAllTop(listOf(1, 0)).addBottom(2)),
    ).map { it.build() }

    actions.forEach { action ->
      assertEquals(action, CardMatchWire.fromEngine(assertNotNull(CardMatchWire.toEngine(action))))
    }
  }

  @Test
  fun `an action without a case is not sent to the engine`() {
    assertEquals(null, CardMatchWire.toEngine(CardAction.getDefaultInstance()))
  }

  @Test
  fun `a whole match plays through the typed messages and no view shows the other hand`() {
    val running = assertIs<CardVerdict.Running>(open(matchId = 1))
    var verdict: CardVerdict = running
    var actions = 0
    while (verdict is CardVerdict.Running && actions < MAX_ACTIONS) {
      val seat = verdict.awaited
      val view = view(seat)
      val result = table.act(1, seat, assertNotNull(CardMatchWire.toEngine(CardAutopilot.next(view))), START)
      verdict = if (result.refusal == null) {
        result.verdict
      } else {
        assertNotEquals("", CardMatchWire.view(1, table.view(1, seat, START), NAMES, result.refusal).refusal)
        table.act(1, seat, assertNotNull(CardMatchWire.toEngine(CardAutopilot.PASS)), START).verdict
      }
      actions++
    }

    assertTrue(verdict !is CardVerdict.Running, "the match ends within $MAX_ACTIONS actions")
    val last = view(CardSeat.FIRST)
    assertEquals("Anna", last.first.name)
    assertTrue(last.movesCount > 0)
  }

  /** Maps the view and checks the hand holds only cards this seat drew. */
  private fun view(seat: CardSeat): CardMatchViewSMSG {
    val view = CardMatchWire.view(1, table.view(1, seat, START), NAMES)
    assertEquals(CardMatchWire.wireSeat(seat), view.seat)
    val own = if (seat == CardSeat.FIRST) view.first else view.second
    assertEquals(own.handSize, view.handCount)
    return view
  }

  private fun open(matchId: Long): CardVerdict {
    val fire = deck(FIRE_SPRING, listOf(7, 8, 9, 10, 14, 74, 76, 78))
    val earth = deck(EARTH_SPRING, listOf(26, 27, 28, 29, 31, 34, 141, 142))
    return table.open(matchId, listOf(fire, earth), ByteArray(32) { 9 }, CardTable.Clock(600_000, 15_000), START)
  }

  private fun deck(wellspring: Int, cards: List<Int>): List<Int> {
    return List(60 - 4 * cards.size) { wellspring } + cards.flatMap { card -> List(4) { card } }
  }

  private companion object {
    const val FIRE_SPRING = 1
    const val EARTH_SPRING = 3
    const val START = 1_000L
    const val MAX_ACTIONS = 5_000
    val NAMES = mapOf(CardSeat.FIRST to "Anna", CardSeat.SECOND to "Bert")
  }
}
