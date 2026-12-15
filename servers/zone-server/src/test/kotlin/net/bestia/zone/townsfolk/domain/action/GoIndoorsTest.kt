package net.bestia.zone.townsfolk.domain.action

import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.townsfolk.ecs.IndoorRegistry
import net.bestia.zone.townsfolk.ecs.Townsfolk
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Going to bed: gone from the map while nobody can see, asleep in the bed while somebody can. */
class GoIndoorsTest {

  private val indoors = IndoorRegistry()
  private val players = ActivePlayerAOIService()
  private val world = testWorld()
  private val person = world.createEntity { id -> add(id, Townsfolk(IDENTITY)) }

  @Test
  fun `with nobody about, the townsperson is taken off the map and remembered at their bed`() {
    val status = goIndoors().tick(context())

    assertEquals(Status.SUCCESS, status)
    assertFalse(world.isAlive(person))
    assertTrue(indoors.isIndoors(IDENTITY))
  }

  @Test
  fun `with a player in the house, they lie down in the bed and stay on the map`() {
    players.setEntityPosition(PLAYER_ACCOUNT, Vec3L(BED.x + 3, BED.y, BED.z))

    val status = goIndoors().tick(context())

    assertEquals(Status.RUNNING, status)
    assertTrue(world.isAlive(person))
    assertFalse(indoors.isIndoors(IDENTITY))
  }

  @Test
  fun `a player far down the street does not keep anybody up`() {
    players.setEntityPosition(PLAYER_ACCOUNT, Vec3L(BED.x + EnterHomeActionTemplate.WATCH_RADIUS * 3, BED.y, BED.z))

    goIndoors().tick(context())

    assertFalse(world.isAlive(person))
  }

  private fun goIndoors(): GoIndoors {
    return GoIndoors(BED, HourWindow(22, 6), indoors, players, SleepAtHomeActionTemplate.sleepUntilMorning())
  }

  private fun context(): BtContext {
    return BtContext(
      world = world,
      entityId = person,
      memory = Blackboard(),
      state = WorldState.EMPTY,
      deltaTime = 0.05f,
      currentTick = 0L,
      tickRate = 20,
    )
  }

  private companion object {
    const val IDENTITY = 77L
    const val PLAYER_ACCOUNT = 5L
    val BED = Vec3L(100, 100, 10)
  }
}
