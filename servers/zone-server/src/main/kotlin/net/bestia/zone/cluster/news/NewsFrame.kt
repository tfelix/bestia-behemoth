package net.bestia.zone.cluster.news

import java.nio.ByteBuffer

/**
 * One news on the wire. News of one [streamId] are numbered from 1 with no gap, so the receiver sees a lost
 * one. A new stream starts when either node starts anew.
 */
class NewsFrame(val streamId: Long, val seq: Long, val news: ByteArray) {

  /** The sender had to drop news it kept for the receiver. Nothing can bring the receiver up to date now. */
  val tellsOfDroppedNews: Boolean
    get() {
      return seq == DROPPED
    }

  fun encode(): ByteArray {
    return ByteBuffer.allocate(HEADER_BYTES + news.size).putLong(streamId).putLong(seq).put(news).array()
  }

  companion object {
    private const val HEADER_BYTES = 2 * Long.SIZE_BYTES
    private const val DROPPED = 0L

    fun ofDroppedNews(streamId: Long): NewsFrame {
      return NewsFrame(streamId, DROPPED, ByteArray(0))
    }

    fun decode(payload: ByteArray): NewsFrame {
      val buffer = ByteBuffer.wrap(payload)
      val streamId = buffer.long
      val seq = buffer.long

      return NewsFrame(streamId, seq, ByteArray(buffer.remaining()).also { buffer.get(it) })
    }
  }
}
