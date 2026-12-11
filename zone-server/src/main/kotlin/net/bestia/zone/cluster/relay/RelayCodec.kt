package net.bestia.zone.cluster.relay

import net.bestia.account.Authority
import net.bestia.zone.cluster.link.LinkProtocolException
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/** Each kind travels on a link topic of its own, so the bytes carry no kind. */
object RelayCodec {

  fun encode(message: RelayMessage.ToClients): ByteArray {
    val size = 1 + Int.SIZE_BYTES + message.accountIds.size * Long.SIZE_BYTES +
      Int.SIZE_BYTES + message.envelopes.sumOf { Int.SIZE_BYTES + it.size }
    val buffer = ByteBuffer.allocate(size)

    buffer.put(if (message.skipBusy) 1 else 0)
    buffer.putInt(message.accountIds.size)
    message.accountIds.forEach { buffer.putLong(it) }
    buffer.putInt(message.envelopes.size)
    message.envelopes.forEach { buffer.putInt(it.size).put(it) }
    return buffer.array()
  }

  fun toClients(bytes: ByteArray): RelayMessage.ToClients {
    return reading(bytes) { buffer ->
      val skipBusy = buffer.get() != 0.toByte()
      val accountIds = LongArray(count(buffer, Long.SIZE_BYTES)) { buffer.getLong() }
      val envelopes = List(count(buffer, Int.SIZE_BYTES)) { sized(buffer) }

      RelayMessage.ToClients(accountIds, envelopes, skipBusy)
    }
  }

  fun encode(message: RelayMessage.Close): ByteArray {
    return written { out ->
      out.writeLong(message.accountId)
      out.writeUTF(message.reason)
    }
  }

  fun close(bytes: ByteArray): RelayMessage.Close {
    return reading(bytes) { buffer -> RelayMessage.Close(buffer.getLong(), text(buffer)) }
  }

  fun encode(message: RelayMessage.Connected): ByteArray {
    return written { out ->
      out.writeLong(message.accountId)
      out.writeUTF(message.httpTicket)
      out.writeInt(message.authorities.size)
      message.authorities.forEach { out.writeUTF(it.name) }
    }
  }

  fun connected(bytes: ByteArray): RelayMessage.Connected {
    return reading(bytes) { buffer ->
      val accountId = buffer.getLong()
      val ticket = text(buffer)
      val authorities = List(count(buffer, Short.SIZE_BYTES)) { authority(text(buffer)) }

      RelayMessage.Connected(accountId, authorities.toSet(), ticket)
    }
  }

  private fun authority(name: String): Authority {
    return Authority.entries.firstOrNull { it.name == name } ?: throw LinkProtocolException("Unknown authority $name")
  }

  fun encode(message: RelayMessage.FromClient): ByteArray {
    return ByteBuffer.allocate(Long.SIZE_BYTES + message.envelope.size).putLong(message.accountId).put(message.envelope).array()
  }

  fun fromClient(bytes: ByteArray): RelayMessage.FromClient {
    return reading(bytes) { buffer ->
      RelayMessage.FromClient(buffer.getLong(), ByteArray(buffer.remaining()).also { buffer.get(it) })
    }
  }

  fun encode(message: RelayMessage.Disconnected): ByteArray {
    return ByteBuffer.allocate(Long.SIZE_BYTES).putLong(message.accountId).array()
  }

  fun disconnected(bytes: ByteArray): RelayMessage.Disconnected {
    return reading(bytes) { buffer -> RelayMessage.Disconnected(buffer.getLong()) }
  }

  private fun written(write: (DataOutputStream) -> Unit): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use(write)
    return bytes.toByteArray()
  }

  private fun <T> reading(bytes: ByteArray, read: (ByteBuffer) -> T): T {
    try {
      return read(ByteBuffer.wrap(bytes))
    } catch (_: BufferUnderflowException) {
      throw LinkProtocolException("Relay message of ${bytes.size} bytes ends too early")
    }
  }

  /** A count that promises more than the bytes left is refused before anything is allocated for it. */
  private fun count(buffer: ByteBuffer, bytesEach: Int): Int {
    val count = buffer.getInt()
    if (count < 0 || count.toLong() * bytesEach > buffer.remaining()) {
      throw LinkProtocolException("Relay message names $count items in ${buffer.remaining()} bytes")
    }
    return count
  }

  private fun sized(buffer: ByteBuffer): ByteArray {
    return ByteArray(count(buffer, 1)).also { buffer.get(it) }
  }

  /** The counterpart of `DataOutputStream.writeUTF` for the plain names and reasons sent here. */
  private fun text(buffer: ByteBuffer): String {
    val length = buffer.getShort().toInt() and 0xFFFF
    if (length > buffer.remaining()) throw LinkProtocolException("Relay text of $length bytes in ${buffer.remaining()}")

    return String(ByteArray(length).also { buffer.get(it) }, Charsets.UTF_8)
  }
}
