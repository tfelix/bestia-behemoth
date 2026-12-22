package net.bestia.zone.master.bestia

import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.movement.ecs.Speed
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spawns the bestias the scenario fixture created into a world of its own; it changes nothing. */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class PlayerBestiaSpeedTest {

  @Autowired
  private lateinit var spawner: PlayerBestiaEntitySpawner

  @Test
  fun `an owned bestia walks at the speed of its species`() {
    val world = testWorld()
    val bestias = spawner.loadWithin(CellSet.All)

    spawner.spawnAtBoot(world, bestias)

    assertTrue(bestias.any { it.row.bestia.moveSpeed != Speed.MASTER_SPEED }, "the fixture has a species with its own speed")
    for (bestia in bestias) {
      assertEquals(bestia.row.bestia.moveSpeed, world.getOrThrow(bestia.entityId, Speed::class).baseSpeed)
    }
  }
}
