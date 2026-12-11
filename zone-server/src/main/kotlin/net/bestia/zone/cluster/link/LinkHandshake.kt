package net.bestia.zone.cluster.link

/** What two nodes say before the first [LinkFrame], in this order: challenge, hello, then welcome or refused. */
sealed interface LinkHandshake {

  /** @property nonce fresh per connection, so a recorded hello proves nothing on another one */
  class Challenge(val version: Int, val nonce: ByteArray) : LinkHandshake

  /**
   * @property to the node the dialer means to reach; the address it used may belong to another node by now
   * @property proof see [LinkProof]
   */
  class Hello(val from: LinkPeer, val to: Int, val stream: LinkStream, val proof: ByteArray) : LinkHandshake

  /** @property incarnation of the node that accepted */
  class Welcome(val incarnation: Long) : LinkHandshake

  class Refused(val reason: String) : LinkHandshake

  companion object {
    /** Nodes of different versions do not talk: a payload of one build may mean something else in the other. */
    const val VERSION = 1
  }
}
