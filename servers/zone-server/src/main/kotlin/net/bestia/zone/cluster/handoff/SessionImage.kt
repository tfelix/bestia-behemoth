package net.bestia.zone.cluster.handoff

import net.bestia.account.Authority
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.session.ConnectionInfoService.PlayerEntity
import net.bestia.zone.util.EntityId
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * What a node knows of a player in play, as it travels with the master to another node.
 *
 * @property gatewayNodeId the node that holds the client's connection
 * @property owned the owned bestias that travel along; one that stays is no part of the session there
 * @property announced the chunks the client was offered
 * @property sent the chunks the client holds
 * @property masterCopy set when the master stays behind
 * @property moveId names one move of a session without its entities, so that it can be taken back; else 0
 */
class SessionImage(
  val accountId: Long,
  val authorities: Set<Authority>,
  val httpTicket: String,
  val gatewayNodeId: Int,
  val masterId: Long,
  val masterEntityId: EntityId,
  val activeEntityId: EntityId,
  val owned: List<PlayerEntity>,
  val announced: List<ChunkPos>,
  val sent: List<ChunkPos>,
  val masterCopy: MasterCopy? = null,
  val moveId: Long = 0L,
) {

  /** The same session, with the player driving [entityId]. */
  fun driving(entityId: EntityId, moveId: Long): SessionImage {
    return SessionImage(
      accountId, authorities, httpTicket, gatewayNodeId, masterId, masterEntityId, entityId, owned, announced, sent, masterCopy, moveId,
    )
  }

  fun writeTo(out: DataOutputStream) {
    out.writeLong(accountId)
    out.writeInt(authorities.size)
    authorities.forEach { out.writeUTF(it.name) }
    out.writeUTF(httpTicket)
    out.writeInt(gatewayNodeId)
    out.writeLong(masterId)
    out.writeLong(masterEntityId)
    out.writeLong(activeEntityId)
    out.writeInt(owned.size)
    for (bestia in owned) {
      out.writeLong(bestia.playerBestiaId)
      out.writeLong(bestia.entityId)
    }
    writeChunks(out, announced)
    writeChunks(out, sent)
    out.writeLong(moveId)
    out.writeBoolean(masterCopy != null)
    masterCopy?.let {
      out.writeInt(it.ownerNodeId)
      out.writeInt(it.image.size)
      out.write(it.image)
    }
  }

  private fun writeChunks(out: DataOutputStream, chunks: List<ChunkPos>) {
    out.writeInt(chunks.size)
    for (chunk in chunks) {
      out.writeInt(chunk.x)
      out.writeInt(chunk.y)
      out.writeInt(chunk.z)
    }
  }

  companion object {
    fun readFrom(input: DataInputStream): SessionImage {
      return SessionImage(
        accountId = input.readLong(),
        authorities = List(input.readInt()) { Authority.valueOf(input.readUTF()) }.toSet(),
        httpTicket = input.readUTF(),
        gatewayNodeId = input.readInt(),
        masterId = input.readLong(),
        masterEntityId = input.readLong(),
        activeEntityId = input.readLong(),
        owned = List(input.readInt()) { PlayerEntity(input.readLong(), input.readLong()) },
        announced = readChunks(input),
        sent = readChunks(input),
        moveId = input.readLong(),
        masterCopy = if (input.readBoolean()) MasterCopy(input.readInt(), input.readNBytes(input.readInt())) else null,
      )
    }

    private fun readChunks(input: DataInputStream): List<ChunkPos> {
      return List(input.readInt()) { ChunkPos(input.readInt(), input.readInt(), input.readInt()) }
    }
  }
}
