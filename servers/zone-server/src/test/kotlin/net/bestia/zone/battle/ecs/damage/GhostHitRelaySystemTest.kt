package net.bestia.zone.battle.ecs.damage

import io.mockk.every
import io.mockk.mockk
import io.mockk.verifyOrder
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.session.ConnectionInfoService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GhostHitRelaySystemTest {

  private val sent = mutableListOf<Pair<Int, GhostHits>>()
  private val link = mockk<NodeLink> {
    every { send(any(), LinkTopic.GHOST_HITS, any()) } answers {
      sent += firstArg<Int>() to GhostHits.decode(thirdArg())
      true
    }
  }
  private val feed = mockk<GhostFeed>(relaxed = true)
  private val world = testWorld(systems = listOf(GhostHitRelaySystem(link, feed, MasterEntityResolver(ConnectionInfoService())), ReceivedDamageSystem()))

  @Test
  fun `a hit on a ghost goes to its owner and takes nothing from the copy`() {
    val ghost = world.createEntity { id ->
      add(id, Health(10, 10))
      add(id, Ghost(OWNER))
      add(id, IncomingDamage()).add(4, ATTACKER)
    }

    world.tick(TICK)
    world.tick(TICK)

    verifyOrder {
      feed.showNow(any(), OWNER, ATTACKER)
      link.send(OWNER, LinkTopic.GHOST_HITS, any())
    }
    assertEquals(listOf(OWNER), sent.map { it.first })
    assertEquals(ghost, sent.single().second.targetId)
    assertEquals(listOf(IncomingDamage.DamageAmount(4, ATTACKER)), sent.single().second.hits)
    assertEquals(10, world.get(ghost, Health::class)?.current)
    assertNull(world.get(ghost, IncomingDamage::class))
  }

  @Test
  fun `a hit on an entity of this node lands here and goes nowhere`() {
    val own = world.createEntity { id ->
      add(id, Health(10, 10))
      add(id, IncomingDamage()).add(4, ATTACKER)
    }

    world.tick(TICK)

    assertEquals(emptyList(), sent)
    assertEquals(6, world.get(own, Health::class)?.current)
  }

  private companion object {
    const val OWNER = 32
    const val ATTACKER = 901L
    const val TICK = 0.05f
  }
}
