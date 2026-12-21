package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementTreasuries
import net.bestia.zone.economy.WorldMoneySupply
import net.bestia.zone.worldevent.contract.ContributionLedger
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A town's books are kept by one node. Coin that moves at the town on another node is booked by that one. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderEconomyTest {

  private lateinit var world: SplitWorld
  private var town = 0

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    val player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
    town = world.west.bean<WorldMoneySupply>().economyTowns().first { world.west.bean<SettlementEconomyService>().isOwn(it) }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `every town's books are kept by one node`() {
    val towns = world.west.bean<WorldMoneySupply>().economyTowns()
    val keepers = towns.map { town ->
      listOf(world.west, world.east).count { it.bean<SettlementEconomyService>().isOwn(town) }
    }

    assertTrue(towns.isNotEmpty())
    assertEquals(emptyList(), keepers.filter { it != 1 })
  }

  @Test
  fun `coin given to a town on the other node is booked by the node that keeps its books`() {
    val before = heldOn(world.west)

    world.onTick(world.east) { world.east.bean<SettlementEconomyService>().receive(town, COINS) }

    await().atMost(WAIT).until { abs(heldOn(world.west) - before - COINS) < 1.0 }

    // The keeper's save tells the others what the town holds now.
    world.onTick(world.west) {
      world.west.bean<SettlementEconomyService>().flush()
      world.west.bean<SettlementTreasuries>().flush()
    }
    await().atMost(WAIT).until { abs(heldOn(world.east) - before - COINS) < 1.0 }
  }

  @Test
  fun `what a master did for an event on one node counts on the other`() {
    val key = ContributionLedger.Key("border-test", 1L)

    world.west.bean<ContributionLedger>().add(key, 987_010L, "player1", ContributionLedger.Axis.WORK, 3.0)
    await().atMost(WAIT).until { world.east.bean<ContributionLedger>().sharesOf(key).size == 1 }

    world.east.bean<ContributionLedger>().forget(key)
    await().atMost(WAIT).until { world.west.bean<ContributionLedger>().sharesOf(key).isEmpty() }
  }

  private fun heldOn(node: ZoneNode): Double {
    return world.onTick(node) {
      val fairShare = node.bean<SettlementEconomyService>().referenceOf(town)?.treasury ?: 0.0
      node.bean<SettlementTreasuries>().of(town, fairShare)
    }
  }

  private companion object {
    const val COINS = 500L
  }
}
