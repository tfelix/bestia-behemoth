package net.bestia.zone.cluster.link

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Shows that a dialing node knows the cluster's secret without sending it: a keyed hash over the challenge of
 * this connection and over everything the hello claims.
 */
class LinkProof(secret: String) {

  private val key = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), ALGORITHM)

  fun of(nonce: ByteArray, from: LinkPeer, to: Int, stream: LinkStream): ByteArray {
    val claims = ByteBuffer.allocate(3 * Int.SIZE_BYTES + Long.SIZE_BYTES)
      .putInt(from.nodeId).putLong(from.incarnation).putInt(to).putInt(stream.wireId)
      .array()

    val mac = Mac.getInstance(ALGORITHM)
    mac.init(key)
    mac.update(nonce)
    return mac.doFinal(claims)
  }

  fun holds(hello: LinkHandshake.Hello, nonce: ByteArray): Boolean {
    return MessageDigest.isEqual(of(nonce, hello.from, hello.to, hello.stream), hello.proof)
  }

  private companion object {
    const val ALGORITHM = "HmacSHA256"
  }
}
