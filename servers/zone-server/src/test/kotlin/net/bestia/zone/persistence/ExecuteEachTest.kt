package net.bestia.zone.persistence

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate

class ExecuteEachTest {

  private var transactionsRun = 0
  private val transactions = mockk<TransactionTemplate> {
    every { execute<Any?>(any()) } answers {
      transactionsRun++
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk())
    }
  }

  @Test
  fun `a row that fails does not hold up the ones after it`() {
    val answers = transactions.executeEach(listOf(1, 2, 3)) { row ->
      check(row != 2)
      "row $row"
    }

    assertEquals(listOf("row 1", "row 3"), answers)
    assertEquals(3, transactionsRun, "each in a transaction of its own")
  }
}
