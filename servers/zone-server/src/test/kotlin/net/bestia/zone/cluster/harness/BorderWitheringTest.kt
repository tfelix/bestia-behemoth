package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.doomsday.persistence.StoredCorruptionCrystal
import net.bestia.zone.doomsday.persistence.StoredCorruptionCrystalRepository
import net.bestia.zone.doomsday.withering.CorruptionCrystals
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.entity.ecs.EventCreature
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Each node raises the crystals of the Withering that stand on its own ground. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderWitheringTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.west.bean<StoredCorruptionCrystalRepository>().deleteAll()
    listOf(world.west, world.east).forEach { it.bean<CorruptionCrystals>().keep(emptyList(), LEVEL) }
    world.giveBack()
  }

  @Test
  fun `a crystal stands once, on the node that owns its ground, and is not taken for broken by the other`() {
    val rows = world.west.bean<StoredCorruptionCrystalRepository>()
    rows.save(crystalAt(player.home))
    rows.save(crystalAt(player.acrossTheBorder))
    val stored = rows.findAll()

    repeat(2) {
      world.west.bean<CorruptionCrystals>().keep(stored, LEVEL)
      world.east.bean<CorruptionCrystals>().keep(stored, LEVEL)
      await().atMost(WAIT).until { crystalsOn(world.west) == 1 && crystalsOn(world.east) == 1 }
    }

    assertEquals(1, crystalsOn(world.west))
    assertEquals(1, crystalsOn(world.east))
    assertTrue(world.west.bean<CorruptionCrystals>().takeBroken().isEmpty())
    assertTrue(world.east.bean<CorruptionCrystals>().takeBroken().isEmpty())
  }

  private fun crystalAt(place: Vec3L): StoredCorruptionCrystal {
    val voxel = world.west.bean<WorldService>().config.voxelSize

    return StoredCorruptionCrystal(place.x * voxel, place.y * voxel)
  }

  private fun crystalsOn(node: ZoneNode): Int {
    return world.onTick(node) {
      var count = 0
      query(EventCreature::class).each { _ -> count++ }
      count
    }
  }

  private companion object {
    const val LEVEL = 20
  }
}
