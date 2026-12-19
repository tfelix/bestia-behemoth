package net.bestia.zone.item.ecs

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.ghost.GhostBand
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.ValueCodec
import net.bestia.zone.ecs.core.WorldView
import org.springframework.stereotype.Component

/**
 * Sends an [InventoryPatch] to the node that simulates the bag. The database has moved already, so a patch that
 * gets lost costs nothing but the sight of it: the next login reads the truth.
 */
@Component
class DistantBags(
  private val world: WorldView,
  private val link: NodeLink,
  private val band: GhostBand,
) {

  /** @return false when the bag is this node's own to change */
  fun carry(patch: InventoryPatch): Boolean {
    if (!band.hasNeighbours()) return false

    val nodes = world.read {
      when {
        // Not known here at all: it may play far away on any node, and only its own node acts on the patch.
        !isAlive(patch.entityId) -> link.connectedPeers().map { it.nodeId }
        isGhost(patch.entityId) -> listOfNotNull(ghostOwnerOf(patch.entityId))
        else -> null
      }
    } ?: return false

    val payload = ValueCodec.encode(patch)
    for (nodeId in nodes) {
      if (!link.send(nodeId, LinkTopic.INVENTORY_PATCH, payload)) {
        LOG.warn { "Node $nodeId did not take the bag change of entity ${patch.entityId}; its player sees it at the next login" }
      }
    }

    return true
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
