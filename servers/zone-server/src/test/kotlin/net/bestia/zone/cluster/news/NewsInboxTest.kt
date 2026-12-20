package net.bestia.zone.cluster.news

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewsInboxTest {

  private val sut = NewsInbox()

  @Test
  fun `a news is taken once, and not before the one that was told first`() {
    assertFalse(sut.isNext(SENDER, frame(2)))
    assertTrue(sut.isNext(SENDER, frame(1)))
    assertFalse(sut.isNext(SENDER, frame(1)))
    assertTrue(sut.isNext(SENDER, frame(2)))
  }

  @Test
  fun `a new stream of a node starts at one again`() {
    sut.isNext(SENDER, frame(1))
    sut.isNext(SENDER, frame(2))

    assertTrue(sut.isNext(SENDER, frame(1, streamId = 8L)))
  }

  @Test
  fun `what was heard is confirmed once, and again after the sender repeats itself`() {
    sut.isNext(SENDER, frame(1))

    assertEquals(listOf(1L), sut.takeConfirmations().map { it.upToSeq })
    assertTrue(sut.takeConfirmations().isEmpty())

    sut.isNext(SENDER, frame(1))

    assertEquals(listOf(1L), sut.takeConfirmations().map { it.upToSeq })
  }

  private fun frame(seq: Long, streamId: Long = 7L): NewsFrame {
    return NewsFrame(streamId, seq, ByteArray(0))
  }

  private companion object {
    const val SENDER = 1
  }
}
