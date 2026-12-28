package net.bestia.zone.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountBudgetsTest {

  private var now = 0L
  private val budgets = AccountBudgets(perSecond = 1f, burst = 3f) { now }

  @Test
  fun `a burst goes through, then as much as the time allows`() {
    assertEquals(3, (1..10).count { budgets.spend(ACCOUNT) })

    now += 2_000L

    assertEquals(2, (1..10).count { budgets.spend(ACCOUNT) })
  }

  @Test
  fun `one account's budget is not another's`() {
    do {
      val hadBudget = budgets.spend(ACCOUNT)
    } while (hadBudget)

    assertTrue(budgets.spend(ACCOUNT + 1))
    assertFalse(budgets.spend(ACCOUNT))
  }

  private companion object {
    const val ACCOUNT = 7L
  }
}
