package net.bestia.zone.cluster.watch

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import net.bestia.bnet.proto.EnvelopeProto.Envelope
import net.bestia.bnet.proto.StateBatchSmsgProto.EntityUpdate
import net.bestia.bnet.proto.StateBatchSmsgProto.StateBatchSMSG
import net.bestia.zone.cluster.relay.RelayMessage
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The viewer's side: which entities each other node shows this node's players right now. An owner that
 * crashes takes none of them back, so this node has to know them.
 *
 * Read off the frames as they pass, so it holds what went to the client and nothing the owner only meant to send.
 */
@Component
class ShownEntities {

  private val byOwner = ConcurrentHashMap<Int, ConcurrentHashMap<Long, MutableSet<Long>>>()

  fun record(ownerNodeId: Int, frames: RelayMessage.ToClients) {
    for (envelope in frames.envelopes) {
      eachEntityUpdateIn(envelope) { entityId, vanishes ->
        for (accountId in frames.accountIds) {
          if (vanishes) hide(ownerNodeId, accountId, entityId) else show(ownerNodeId, accountId, entityId)
        }
      }
    }
  }

  private fun show(ownerNodeId: Int, accountId: Long, entityId: Long) {
    byOwner.computeIfAbsent(ownerNodeId) { ConcurrentHashMap() }
      .computeIfAbsent(accountId) { ConcurrentHashMap.newKeySet() }
      .add(entityId)
  }

  private fun hide(ownerNodeId: Int, accountId: Long, entityId: Long) {
    byOwner[ownerNodeId]?.get(accountId)?.remove(entityId)
  }

  /** @return per account the entities [ownerNodeId] showed it; they count as not shown from now on */
  fun takeOf(ownerNodeId: Int): Map<Long, Set<Long>> {
    val shown = byOwner.remove(ownerNodeId) ?: return emptyMap()

    return shown.filterValues { it.isNotEmpty() }
  }

  fun forget(accountId: Long) {
    byOwner.values.forEach { it.remove(accountId) }
  }

  /**
   * Walks the wire bytes and skips all but the entity ids: most frames carry positions or a chunk, and
   * building their messages only to throw them away would cost more than the relay itself.
   */
  private fun eachEntityUpdateIn(envelope: ByteArray, found: (entityId: Long, vanishes: Boolean) -> Unit) {
    val input = CodedInputStream.newInstance(envelope)
    eachField(input, Envelope.STATE_BATCH_FIELD_NUMBER) {
      eachField(input, StateBatchSMSG.UPDATES_FIELD_NUMBER) {
        readUpdate(input, found)
      }
    }
  }

  private fun readUpdate(input: CodedInputStream, found: (entityId: Long, vanishes: Boolean) -> Unit) {
    var entityId = 0L
    var vanishes = false

    while (true) {
      val tag = input.readTag()
      if (tag == 0) break

      when (WireFormat.getTagFieldNumber(tag)) {
        EntityUpdate.ENTITY_ID_FIELD_NUMBER -> entityId = input.readFixed64()
        EntityUpdate.VANISH_FIELD_NUMBER -> {
          vanishes = true
          input.skipField(tag)
        }
        else -> input.skipField(tag)
      }
    }

    found(entityId, vanishes)
  }

  /** Calls [read] inside every length-delimited field [fieldNumber] of the message [input] stands in. */
  private fun eachField(input: CodedInputStream, fieldNumber: Int, read: () -> Unit) {
    while (true) {
      val tag = input.readTag()
      if (tag == 0) return

      if (WireFormat.getTagFieldNumber(tag) != fieldNumber) {
        input.skipField(tag)
        continue
      }

      val outer = input.pushLimit(input.readRawVarint32())
      read()
      input.popLimit(outer)
    }
  }
}
