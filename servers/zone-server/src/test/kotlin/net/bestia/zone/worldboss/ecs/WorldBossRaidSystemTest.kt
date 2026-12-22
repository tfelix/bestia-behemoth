package net.bestia.zone.worldboss.ecs

import io.mockk.every
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.worldboss.WorldBossFixture
import net.bestia.zone.worldboss.WorldBossState
import net.bestia.zone.worldboss.agenda.BossRaids
import org.junit.jupiter.api.Test

class WorldBossRaidSystemTest {

  private val fixture = WorldBossFixture()
  private var isOwnGround = true
  private val world = testWorld(
    systems = listOf(
      WorldBossRaidSystem(fixture.bosses, fixture.raids, fixture.territory, { isOwnGround }, fixture.worldService, fixture.clock)
    )
  )

  init {
    every { fixture.raids.firstTarget(any()) } returns BossRaids.Target(TOWN, building = 11, Point(3_000, 0))
    every { fixture.raids.nextTarget(any(), any()) } returns BossRaids.Target(TOWN, building = 12, Point(3_020, 0))
  }

  /** Every step of the planner until the raid is over, with the tick going on as in the running server. */
  private fun wholeRaid() {
    do step() while (fixture.state().raid == null)
    do step() while (fixture.state().raid != null)
  }

  private fun step() {
    fixture.step()
    world.tick(1f)
  }

  @Test
  fun `every house of the raid comes down although nobody is near`() {
    wholeRaid()

    verify(atLeast = 1) { fixture.raids.wreck(any(), WorldBossState.Raid(TOWN, listOf(11))) }
    verify(atLeast = 1) { fixture.raids.wreck(any(), WorldBossState.Raid(TOWN, listOf(11, 12))) }
  }

  @Test
  fun `a node leaves the houses on another node's ground alone`() {
    isOwnGround = false

    wholeRaid()

    verify(exactly = 0) { fixture.raids.wreck(any(), any()) }
  }

  @Test
  fun `a house does not come down while the boss is fought in front of it`() {
    do step() while (fixture.state().raid == null || !fixture.state().hasArrived(fixture.now))
    fixture.bosses.change(WorldBossFixture.LAIR) { it.held(0.9, fixture.now, seconds = WorldBossFixture.DAY) }

    repeat(200) { step() }

    verify(exactly = 0) { fixture.raids.wreck(any(), any()) }
  }

  private companion object {
    const val TOWN = 4
  }
}
