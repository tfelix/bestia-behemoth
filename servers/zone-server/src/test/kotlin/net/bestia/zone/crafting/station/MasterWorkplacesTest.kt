package net.bestia.zone.crafting.station

import net.bestia.zone.crafting.station.OwnedStationsFixture.Companion.ACCOUNT
import net.bestia.zone.entity.StaticEntityKind
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MasterWorkplacesTest {

  private val fixture = OwnedStationsFixture()

  @Test
  fun `a master works the nearest of the stations that wait for them`() {
    fixture.givenStation(tilesAway = 3)
    val nearest = fixture.givenStation(tilesAway = 1)

    settle()

    assertEquals(nearest.id, workplace())
  }

  @Test
  fun `the station queued at last goes first, the other one after it`() {
    val first = fixture.givenStation(tilesAway = 1)
    settle()

    val second = fixture.givenStation(tilesAway = 3)
    fixture.workplaces.turnTo(fixture.world, fixture.master, second)
    settle()
    assertEquals(second.id, workplace())

    fixture.emptyQueue(second.id)
    settle()
    assertEquals(first.id, workplace())
  }

  @Test
  fun `a master without any work left has no workplace`() {
    val station = fixture.givenStation(tilesAway = 1)
    settle()

    fixture.emptyQueue(station.id)
    settle()

    assertNull(workplace())
  }

  @Test
  fun `walking away keeps the workplace until another station needs the master`() {
    val left = fixture.givenStation(tilesAway = 1)
    val other = fixture.givenStation(tilesAway = 50)
    settle()

    fixture.moveMasterTo(tiles = 20)
    settle()
    assertEquals(left.id, workplace())

    fixture.moveMasterTo(tiles = 49)
    settle()
    assertEquals(other.id, workplace())
  }

  @Test
  fun `a station out of reach waits for its owner to come`() {
    fixture.givenStation(tilesAway = 20)

    settle()

    assertNull(workplace())
  }

  @Test
  fun `a fire that is out gives way to other work, but is better than none`() {
    val fire = fixture.givenStation(tilesAway = 1, StaticEntityKind.CAMPFIRE)
    fixture.structures.setBurnsOutAt(fire.id, fixture.now.minusSeconds(1))
    settle()
    assertEquals(fire.id, workplace())

    val workbench = fixture.givenStation(tilesAway = 3)
    settle()
    assertEquals(workbench.id, workplace())
  }

  /** Otherwise the two would take turns every second, and tell the owner each time. */
  @Test
  fun `a master stays at a blocked station when the other one is blocked too`() {
    val first = fixture.givenStation(tilesAway = 1)
    val second = fixture.givenStation(tilesAway = 2)
    fixture.work.of(first.id).pause = StationPause.CANNOT_CRAFT
    fixture.work.of(second.id).pause = StationPause.CANNOT_CRAFT

    settle()
    val taken = workplace()
    settle()

    assertEquals(first.id, taken)
    assertEquals(taken, workplace())
  }

  @Test
  fun `the body of a player without a connection works nothing`() {
    fixture.givenStation(tilesAway = 1)
    fixture.connections.removeSession(ACCOUNT)

    settle()

    assertNull(workplace())
  }

  @Test
  fun `a master lets go of a station that waits for a free crafter`() {
    val station = fixture.givenStation(tilesAway = 1)
    settle()

    fixture.structures.setTakesAnyCrafter(station.id, true)
    settle()

    assertNull(workplace())
  }

  private fun settle() {
    fixture.workplaces.settle(fixture.world)
  }

  private fun workplace(): Long? {
    return fixture.workplaceOf(fixture.master)
  }
}
