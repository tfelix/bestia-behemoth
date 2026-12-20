package net.bestia.zone.cluster.news

import org.springframework.stereotype.Component

/** What this node heard of each other node's news, so that it takes each news once and in order. */
@Component
class NewsInbox {

  private class Heard(val streamId: Long, var lastSeq: Long = 0, var owesConfirmation: Boolean = false)

  /** How far a stream was heard, for the node that sends it. */
  class Confirmation(val nodeId: Int, val streamId: Long, val upToSeq: Long)

  private val bySender = HashMap<Int, Heard>()

  /**
   * @return true when [frame] is the next news of [senderId]. False for one heard before, and for one that came
   *   before an earlier one: the sender sends both again
   */
  @Synchronized
  fun isNext(senderId: Int, frame: NewsFrame): Boolean {
    val heard = bySender[senderId]?.takeIf { it.streamId == frame.streamId }
      ?: Heard(frame.streamId).also { bySender[senderId] = it }
    heard.owesConfirmation = true

    if (frame.seq != heard.lastSeq + 1) return false

    heard.lastSeq = frame.seq
    return true
  }

  @Synchronized
  fun takeConfirmations(): List<Confirmation> {
    val owed = bySender.filterValues { it.owesConfirmation }
    owed.values.forEach { it.owesConfirmation = false }

    return owed.map { (nodeId, heard) -> Confirmation(nodeId, heard.streamId, heard.lastSeq) }
  }
}
