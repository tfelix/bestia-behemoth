package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.battle.ecs.attack.AttackSystem
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.MasterEntityResolver
import org.springframework.stereotype.Component as SpringComponent

/**
 * Sends the hits that landed on a ghost to the node that simulates the entity. There they are staged like a
 * hit of that node, so its wards, its death and its loot rules decide what the hit does.
 *
 * A hit is staged at the end of a tick, so it leaves in the next one. Its attacker is shown to the owner first,
 * wherever it stands: the owner's aggro and kill credit ask who it was.
 */
@SpringComponent
class GhostHitRelaySystem(
  private val link: NodeLink,
  private val feed: GhostFeed,
  private val masters: MasterEntityResolver,
) : System {
  override val phase = Phase.COMBAT
  override val after = setOf(AttackSystem::class)
  override val before = setOf(ReceivedDamageSystem::class)

  override val reads: ComponentClassSet = setOf(Ghost::class)
  override val writes: ComponentClassSet = setOf(IncomingDamage::class)

  override fun update(world: World, deltaTime: Float) {
    val landed = ArrayList<Pair<Int, GhostHits>>()

    world.query(Ghost::class, IncomingDamage::class).each { id ->
      val staged = get<IncomingDamage>()
      val hits = staged.drain()

      // Only if still empty, as in `ReceivedDamageSystem`: a hit deferred earlier this tick lands on this instance.
      world.defer {
        if (staged.amounts.isEmpty()) world.remove(id, IncomingDamage::class)
      }

      if (hits.isNotEmpty()) landed += get<Ghost>().ownerNodeId to GhostHits(id, hits)
    }

    // After the tick: showing an attacker reads all of its components.
    if (landed.isNotEmpty()) world.post { landed.forEach { (ownerNodeId, hits) -> send(this, ownerNodeId, hits) } }
  }

  private fun send(world: World, ownerNodeId: Int, landed: GhostHits) {
    val attackers = landed.hits.map { it.sourceEntityId }.distinct()
    // With the master behind a bestia: the owner credits and blames the master for what its bestia did.
    (attackers + attackers.mapNotNull { masters.masterEntityOf(world, it) }).distinct()
      .forEach { feed.showNow(world, ownerNodeId, it) }

    // An owner that cannot be reached is gone or restarting, and its ghosts go with it: the hit hits nothing.
    link.send(ownerNodeId, LinkTopic.GHOST_HITS, landed.encode())
  }
}
