package net.bestia.zone.economy

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * I23 for a settlement's own books: the only coin a town's step moves is its trade with the world beyond the map,
 * and the world reserve is the other side of every coin of it. Moving coin between towns is the Treasury
 * Director's, see [TreasuryBalanceTest].
 */
class CoinConservationTest {

  private val catalogue = EconomyCatalogue().apply { load() }
  private val step = EconomyStep(catalogue, UndamagedCapacity(), UnclaimedProduction())

  private val village = SettlementReference.of(catalogue, settlement = 7, population = 300, wealth = 0.4, traffic = 1.5)

  @Test
  fun `a robbed town buys its stores back, and the reserve gets every coin`() {
    var reserve = PLENTY
    var state = robbedOfStock()
    val opening = reserve + state.treasury

    repeat(120) {
      val next = step.advance(village, state, state.lastStepDay + 1.0, reserve)
      reserve -= next.treasury - state.treasury
      state = next
    }

    assertTrue(state.treasury < village.treasury, "the town bought nothing, so nothing is proved")
    assertEquals(opening, reserve + state.treasury, 1e-6, "coin was created or destroyed over the year")
  }

  @Test
  fun `a glut sold outward is paid out of the reserve`() {
    var reserve = PLENTY
    var state = glutted()
    val opening = reserve + state.treasury

    repeat(60) {
      val next = step.advance(village, state, state.lastStepDay + 1.0, reserve)
      reserve -= next.treasury - state.treasury
      state = next
    }

    assertTrue(state.treasury > village.treasury, "the glut earned nothing, so nothing is proved")
    assertEquals(opening, reserve + state.treasury, 1e-6, "coin was created or destroyed selling the glut")
  }

  @Test
  fun `an empty reserve cannot pay for a glut`() {
    val state = walk(glutted(), reserve = 0.0, days = 60)

    assertEquals(village.treasury, state.treasury, 1e-9, "a town was paid out of a reserve that had nothing in it")
  }

  @Test
  fun `and it still lets a town pay for its imports`() {
    // The cap is on gaining, not on paying. Rationing a payment would strand coin outside the supply.
    val state = walk(robbedOfStock(), reserve = 0.0, days = 30)

    assertTrue(state.treasury < village.treasury, "an empty reserve refused to take a town's coin")
  }

  @Test
  fun `a reserve nobody is short of changes nothing`() {
    // I14 rests on this: while the reserve does not bind, the step is the function it always was, so
    // splitting a catch-up in two still agrees with doing it in one.
    val rationed = walk(glutted(), reserve = PLENTY, days = 45)
    val unlimited = walk(glutted(), reserve = Double.POSITIVE_INFINITY, days = 45)

    assertEquals(unlimited.treasury, rationed.treasury, 1e-12, "a reserve with plenty in it altered the step")
  }

  private fun walk(from: LedgerState, reserve: Double, days: Int): LedgerState {
    var state = from
    var left = reserve

    repeat(days) {
      val next = step.advance(village, state, state.lastStepDay + 1.0, left)
      left -= next.treasury - state.treasury
      state = next
    }

    return state
  }

  /** The stores emptied, the strongbox left alone: the town has to import its way back. */
  private fun robbedOfStock(): LedgerState {
    return LedgerState(
      deltaStock = village.stock.mapValues { (_, reference) -> -reference },
      treasury = village.treasury,
      lastStepDay = START,
    )
  }

  /** Every store at its warehouse ceiling, which the town can only sell outward. */
  private fun glutted(): LedgerState {
    return LedgerState(
      deltaStock = village.stock.mapValues { (commodity, reference) -> village.warehouseCap(commodity) - reference },
      treasury = village.treasury,
      lastStepDay = START,
    )
  }

  private companion object {
    const val START = 412.0

    /** Far more than the village can absorb, so the cap never binds and the accounting is what is tested. */
    const val PLENTY = 1_000_000.0
  }
}
