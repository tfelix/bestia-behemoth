package net.bestia.zone.cluster.harness

import net.bestia.zone.auction.TradeLinks
import net.bestia.zone.auction.TradeOffers
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.honor.HonorLedger
import net.bestia.zone.honor.LocalHonorRegistry
import net.bestia.zone.honor.persistence.LocalHonor
import net.bestia.zone.townsfolk.ecs.TownsfolkDeaths
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourRegistry
import net.bestia.zone.townworks.TownWork
import net.bestia.zone.townworks.TownWorks
import net.bestia.zone.treasure.Relics
import net.bestia.zone.treasure.TreasureCacheRegistry
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** A registry that every node keeps whole: what the west node changes, the east node knows too. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RegistryNewsTest {

  private lateinit var world: SplitWorld

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    // The player gives the east node its cells; once east knows of the player, the two nodes talk.
    val player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `a rumour is heard and forgotten on both nodes`() {
    val rumour = world.onTick(world.west) {
      world.west.bean<RumourRegistry>().add(SETTLEMENT, RumourKind.BOSS_SLAIN, "", 1.0, 9.0, 1.0)
    }

    await().atMost(WAIT).until { eastHears().any { it.id == rumour.id } }

    world.onTick(world.west) { world.west.bean<RumourRegistry>().forget(SETTLEMENT, listOf(rumour)) }

    await().atMost(WAIT).until { eastHears().none { it.id == rumour.id } }
  }

  @Test
  fun `honor and a townsperson's death are known on both nodes`() {
    world.onTick(world.west) {
      world.west.bean<LocalHonorRegistry>().store(MASTER, LocalHonor.Scope.SETTLEMENT, 3L, HonorLedger(earned = 7), "player1")
      world.west.bean<TownsfolkDeaths>().died(TOWNSPERSON)
    }

    await().atMost(WAIT).until {
      world.onTick(world.east) {
        world.east.bean<LocalHonorRegistry>().ledgerOf(MASTER, LocalHonor.Scope.SETTLEMENT, 3L)?.earned == 7 &&
          world.east.bean<TownsfolkDeaths>().isDead(TOWNSPERSON)
      }
    }

    world.onTick(world.west) { world.west.bean<LocalHonorRegistry>().forget(MASTER) }

    await().atMost(WAIT).until {
      world.onTick(world.east) { world.east.bean<LocalHonorRegistry>().ledgerOf(MASTER, LocalHonor.Scope.SETTLEMENT, 3L) == null }
    }
  }

  @Test
  fun `a trade agreement offered on one node is taken and kept on the other`() {
    val from = TradeLinks.Partner(MASTER, "player1")
    val to = TradeLinks.Partner(OTHER_MASTER, "player2")
    val offerId = world.west.bean<TradeOffers>().offer(from, 1L, OTHER_MASTER, 1)

    val taken = await().atMost(WAIT).until({ world.east.bean<TradeOffers>().take(offerId, OTHER_MASTER) }, { it != null })
    assertEquals(from, assertNotNull(taken).from)
    await().atMost(WAIT).until { world.west.bean<TradeOffers>().take(offerId, OTHER_MASTER) == null }

    world.east.bean<TradeLinks>().link(from, to)
    await().atMost(WAIT).until { world.west.bean<TradeLinks>().isLinked(MASTER, OTHER_MASTER) }

    world.west.bean<TradeLinks>().unlink(MASTER, OTHER_MASTER)
    await().atMost(WAIT).until { !world.east.bean<TradeLinks>().isLinked(MASTER, OTHER_MASTER) }
  }

  @Test
  fun `a relic, a dug cache and a donation are known on both nodes`() {
    val relic = world.onTick(world.west) { world.west.bean<Relics>().unearth(0) }
    world.onTick(world.west) {
      world.west.bean<TreasureCacheRegistry>().recordDig(CACHE, 1.5, 1.0, 0.0)
      world.west.bean<TownWorks>().record(SETTLEMENT, TownWork.POST_OFFICE_UPGRADE, MASTER, "player1", 40, 100, Instant.now())
    }

    await().atMost(WAIT).until {
      world.onTick(world.east) {
        world.east.bean<TreasureCacheRegistry>().progressOf(CACHE)?.dugMetres == 1.5 &&
          world.east.bean<TownWorks>().givenBy(SETTLEMENT, TownWork.POST_OFFICE_UPGRADE, MASTER) == 40L
      }
    }
    if (relic != null) {
      await().atMost(WAIT).until { world.east.bean<Relics>().artifactOf(assertNotNull(relic.freshId)) == 0 }
    }
  }

  private fun eastHears() = world.onTick(world.east) { world.east.bean<RumourRegistry>().heardBy(SETTLEMENT).toList() }

  private companion object {
    const val SETTLEMENT = 0
    const val MASTER = 987_001L
    const val OTHER_MASTER = 987_002L
    const val TOWNSPERSON = 987_003L
    const val CACHE = 987_004L
  }
}
