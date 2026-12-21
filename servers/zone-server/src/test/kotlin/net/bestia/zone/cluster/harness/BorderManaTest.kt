package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.field.SharedManaField
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.world.mana.ManaField
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/** One node keeps the mana field, the other holds a copy and hands in what its play added. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderManaTest {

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
    await().atMost(LEASE_WAIT).until { nodes.count { it.bean<SharedManaField>().keepsField() } == 1 }
    keeper = nodes.first { it.bean<SharedManaField>().keepsField() }
    copy = nodes.first { it !== keeper }
    copy.bean<SharedManaField>().exchange()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `mana added on the copy reaches the keeper, and the keeper's field reaches the copy`() {
    copy.bean<ManaField>().add(PLAY_X, PLAY_Y, motes = 100.0)
    copy.bean<SharedManaField>().exchange()
    await().atMost(WAIT).until { keeper.bean<ManaField>().deltaAt(PLAY_X, PLAY_Y) > 0.0 }

    keeper.bean<ManaField>().add(FAR_X, FAR_Y, motes = 50.0)
    keeper.bean<SharedManaField>().exchange()
    await().atMost(WAIT).until { copy.bean<ManaField>().deltaAt(FAR_X, FAR_Y) > 0.0 }
    assertEquals(keeper.bean<ManaField>().deltaAt(PLAY_X, PLAY_Y), copy.bean<ManaField>().deltaAt(PLAY_X, PLAY_Y), 1e-6)

    keeper.bean<ManaField>().clear()
    keeper.bean<SharedManaField>().exchange()
    await().atMost(WAIT).until { copy.bean<ManaField>().tileCount == 0 }
  }

  private companion object {
    val LEASE_WAIT: Duration = Duration.ofSeconds(60)
    const val PLAY_X = 1_000.0
    const val PLAY_Y = 1_000.0
    const val FAR_X = 9_000.0
    const val FAR_Y = 9_000.0
  }
}
