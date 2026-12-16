package net.bestia.zone.cluster.ghost

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Carries what was left on ghosts to the nodes that simulate the entities, see [OwedToOwner]. On the tick, between the systems. */
@Component
class GhostDues(
  kinds: List<OwedToOwner>,
  private val link: NodeLink,
) {

  private val byKind = kinds.associateBy { it.kind }

  init {
    require(byKind.size == kinds.size) { "Two kinds of dues share a wire id: ${kinds.map { it::class.simpleName to it.kind }}" }
  }

  fun carry(world: World) {
    for (kind in byKind.values) {
      kind.take(world) { ghostId, ownerNodeId, payload ->
        val message = ByteBuffer.allocate(HEADER_BYTES + payload.size).putInt(kind.kind).putLong(ghostId).put(payload).array()
        // The owner is gone or restarting, and nothing keeps this for it.
        if (!link.send(ownerNodeId, LinkTopic.GHOST_OWED, message)) {
          LOG.warn { "Lost ${kind::class.simpleName} for entity $ghostId: node $ownerNodeId cannot be reached" }
        }
      }
    }
  }

  fun arrived(world: World, message: ByteArray) {
    val buffer = ByteBuffer.wrap(message)
    val kind = byKind[buffer.int]
    val entityId: EntityId = buffer.long
    val payload = ByteArray(buffer.remaining()).also { buffer.get(it) }

    if (kind == null) {
      LOG.warn { "Dropped dues of an unknown kind for entity $entityId; do both nodes run the same build?" }
      return
    }
    // Dead or gone since, or it changed its node on the way.
    if (!world.isAlive(entityId) || world.isGhost(entityId)) return

    kind.give(world, entityId, payload)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val HEADER_BYTES = Int.SIZE_BYTES + Long.SIZE_BYTES
  }
}
