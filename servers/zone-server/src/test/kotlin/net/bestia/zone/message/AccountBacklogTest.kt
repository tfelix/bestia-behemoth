package net.bestia.zone.message

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccountBacklogTest {

  private val sut = AccountBacklog()
  private var starts = 0

  @Test
  fun `the server's own work counts for nobody`() {
    assertNull(sut.jobQueued())
  }

  @Test
  fun `work after an account's message counts for nobody again`() {
    sut.attributeTo(ACCOUNT) { assertEquals(ACCOUNT, sut.jobQueued()) }

    assertNull(sut.jobQueued())
  }

  @Test
  fun `an account below the limit starts at once`() {
    queue(AccountBacklog.LIMIT - 1)

    sut.whenRoom(ACCOUNT) { starts++ }

    assertEquals(1, starts)
  }

  @Test
  fun `an account at the limit starts once, when a job is done`() {
    queue(AccountBacklog.LIMIT)
    sut.whenRoom(ACCOUNT) { starts++ }
    assertEquals(0, starts)

    repeat(AccountBacklog.LIMIT) { sut.jobDone(ACCOUNT) }

    assertEquals(1, starts)
  }

  private fun queue(jobs: Int) {
    sut.attributeTo(ACCOUNT) { repeat(jobs) { sut.jobQueued() } }
  }

  private companion object {
    const val ACCOUNT = 7L
  }
}
