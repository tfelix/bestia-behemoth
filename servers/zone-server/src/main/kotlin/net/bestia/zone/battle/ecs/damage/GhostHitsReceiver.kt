package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/** The owner's side: the hits another node's entities landed on its copy of an entity of this node. */
@Component
class GhostHitsReceiver(
  private val world: World,
) : LinkReceiver {

  override val topic = LinkTopic.GHOST_HITS

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val landed = GhostHits.decode(payload)

    world.post { stage(this, landed) }
  }

  private fun stage(world: World, landed: GhostHits) {
    // Dead or gone since, or it changed its node on the way: nothing here to hit.
    if (!world.isAlive(landed.targetId) || world.isGhost(landed.targetId)) return

    val staged = world.get(landed.targetId, IncomingDamage::class) ?: world.add(landed.targetId, IncomingDamage())
    landed.hits.forEach { staged.add(it.amount, it.sourceEntityId, it.kind, it.critical) }
  }
}
