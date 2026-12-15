package net.bestia.zone.item

import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.workexp.testGatheringExp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GatheringExpTest {

  @Test
  fun `a resource at or above the gatherer's level is worth all of its effort`() {
    assertEquals(1.0, GatheringExp.worthAt(resourceLevel = 30, gathererLevel = 30))
    assertEquals(1.0, GatheringExp.worthAt(resourceLevel = 60, gathererLevel = 30))
  }

  @Test
  fun `a resource far below the gatherer's level is worth little of it`() {
    assertEquals(6.0 / 55.0, GatheringExp.worthAt(resourceLevel = 1, gathererLevel = 50), 1e-9)
  }

  @Test
  fun `a master is paid for gathering`() {
    val world = testWorld()
    val master = world.createEntity { id ->
      add(id, Master(masterId = 1L, name = "Ayla"))
      add(id, Level(1))
    }

    testGatheringExp().awardEffort(world, master, resourceLevel = 1, effortSeconds = 60.0)

    assertTrue((world.get(master, GainExp::class)?.value ?: 0) > 0)
  }

  @Test
  fun `a gatherer with no level is paid nothing`() {
    val world = testWorld()
    val master = world.createEntity { id -> add(id, Master(masterId = 1L, name = "Ayla")) }

    testGatheringExp().awardEffort(world, master, resourceLevel = 1, effortSeconds = 60.0)

    assertNull(world.get(master, GainExp::class))
  }
}
