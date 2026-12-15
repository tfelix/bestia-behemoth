package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.battle.ecs.attack.AttackSystem
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component as SpringComponent

/**
 * Sends the hits that landed on a ghost to the node that simulates the entity. There they are staged like a
 * hit of that node, so its wards, its death and its loot rules decide what the hit does.
 *
 * A hit is staged at the end of a tick, so it leaves in the next one.
 */
@SpringComponent
class GhostHitRelaySystem(
  private val link: NodeLink,
) : System {
  override val phase = Phase.COMBAT
  override val after = setOf(AttackSystem::class)
  override val before = setOf(ReceivedDamageSystem::class)

  override val reads: ComponentClassSet = setOf(Ghost::class)
  override val writes: ComponentClassSet = setOf(IncomingDamage::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Ghost::class, IncomingDamage::class).each { id ->
      val staged = get<IncomingDamage>()
      val hits = staged.drain()

      // Only if still empty, as in `ReceivedDamageSystem`: a hit deferred earlier this tick lands on this instance.
      world.defer {
        if (staged.amounts.isEmpty()) world.remove(id, IncomingDamage::class)
      }

      // An owner that cannot be reached is gone or restarting, and its ghosts go with it: the hit hits nothing.
      if (hits.isNotEmpty()) link.send(get<Ghost>().ownerNodeId, LinkTopic.GHOST_HITS, GhostHits(id, hits).encode())
    }
  }
}
