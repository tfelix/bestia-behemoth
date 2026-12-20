package net.bestia.zone.cluster.news

import kotlin.random.Random

/**
 * The news for one start of one other node, kept until that node confirms them. Not thread safe: [NodeNews]
 * guards it.
 *
 * @property incarnation the start of the node these news are for. A later start read the rows and needs none.
 */
class NewsOutbox(
  val incarnation: Long,
  private val maxKept: Int = MAX_KEPT,
  private val streamId: Long = Random.nextLong(),
) {

  private class Kept(val frame: NewsFrame, var sentAtNanos: Long)

  private val unconfirmed = ArrayDeque<Kept>()
  private var lastSeq = 0L

  /** True once the node was away for more news than this keeps. It can only start anew then. */
  var droppedNews = false
    private set

  /** @return the frame to send now, or null when this dropped its news */
  fun keep(news: ByteArray, nowNanos: Long): ByteArray? {
    if (droppedNews) return null
    if (unconfirmed.size >= maxKept) {
      droppedNews = true
      unconfirmed.clear()
      return null
    }

    val frame = NewsFrame(streamId, ++lastSeq, news)
    unconfirmed.addLast(Kept(frame, nowNanos))

    return frame.encode()
  }

  fun confirmed(streamId: Long, upToSeq: Long) {
    if (streamId != this.streamId) return

    while (unconfirmed.firstOrNull()?.let { it.frame.seq <= upToSeq } == true) unconfirmed.removeFirst()
  }

  /** Everything unconfirmed, in order, once the oldest of it waits longer than a confirmation takes. */
  fun toSendAgain(nowNanos: Long): List<ByteArray> {
    if (droppedNews) return listOf(NewsFrame.ofDroppedNews(streamId).encode())

    val oldest = unconfirmed.firstOrNull() ?: return emptyList()
    if (nowNanos - oldest.sentAtNanos < SEND_AGAIN_AFTER_NANOS) return emptyList()

    unconfirmed.forEach { it.sentAtNanos = nowNanos }

    return unconfirmed.map { it.frame.encode() }
  }

  companion object {
    /** Three rounds of [NodeNewsClock]: a confirmation leaves with the next round of the receiver. */
    const val SEND_AGAIN_AFTER_NANOS = 3 * NodeNewsClock.ROUND_MILLIS * 1_000_000L

    /** Minutes of news of a busy world. A node cut off for longer is restarted rather than brought up to date. */
    const val MAX_KEPT = 50_000
  }
}
