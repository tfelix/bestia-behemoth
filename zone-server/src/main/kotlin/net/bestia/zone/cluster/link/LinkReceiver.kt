package net.bestia.zone.cluster.link

/** Takes the messages of one [topic] from other nodes. One bean per topic. */
interface LinkReceiver {

  val topic: LinkTopic

  /** Runs on a link thread, never on the tick, and must not wait there: reach the world through `World.post`. */
  fun receive(from: LinkPeer, payload: ByteArray)
}
