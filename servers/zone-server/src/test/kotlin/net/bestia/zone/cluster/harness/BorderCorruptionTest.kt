package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.doomsday.withering.CorruptionField
import net.bestia.zone.doomsday.withering.SharedCorruption
import net.bestia.zone.world.mana.ManaField
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import kotlin.test.Test

/** One node keeps the corruption, the other holds a copy and hands in what was healed on its ground. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderCorruptionTest {

  private lateinit var world: SplitWorld
  private lateinit var keeper: ZoneNode
  private lateinit var copy: ZoneNode

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    val player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }

    // The lease is taken with a node's heartbeat.
    val nodes = listOf(world.west, world.east)
    await().atMost(LEASE_WAIT).until { nodes.count { it.bean<SharedCorruption>().keepsField() } == 1 }
    keeper = nodes.first { it.bean<SharedCorruption>().keepsField() }
    copy = nodes.first { it !== keeper }
    copy.bean<SharedCorruption>().exchange()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `corruption reaches the copy, a healing on the copy reaches the keeper, and healed land is dropped on both`() {
    keeper.bean<CorruptionField>().change(CELL, 0.5)
    keeper.bean<SharedCorruption>().exchange()
    await().atMost(WAIT).until { copy.bean<CorruptionField>().intensityOf(CELL) > 0.4 }

    copy.bean<CorruptionField>().change(CELL, -0.2)
    copy.bean<SharedCorruption>().exchange()
    await().atMost(WAIT).until { keeper.bean<CorruptionField>().intensityOf(CELL) < 0.4 }

    keeper.bean<CorruptionField>().change(CELL, -1.0)
    keeper.bean<CorruptionField>().dropHealed()
    keeper.bean<SharedCorruption>().exchange()
    await().atMost(WAIT).until { copy.bean<CorruptionField>().tileCount == 0 }
  }

  private companion object {
    val LEASE_WAIT: Duration = Duration.ofSeconds(60)
    val CELL = ManaField.Cell(40, 40)
  }
}
