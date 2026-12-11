package net.bestia.zone.cluster.link

/** What travels between two nodes once they know each other. */
sealed interface LinkFrame {

  class Message(val topic: LinkTopic, val payload: ByteArray) : LinkFrame

  /** @property callId chosen by the caller and unique only there */
  class Request(val callId: Long, val topic: LinkTopic, val payload: ByteArray) : LinkFrame

  /** @property failure why the responder gave no answer; null when [payload] is the answer */
  class Response(val callId: Long, val failure: String?, val payload: ByteArray) : LinkFrame
}
