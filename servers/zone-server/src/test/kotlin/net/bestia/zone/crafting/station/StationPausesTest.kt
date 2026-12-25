package net.bestia.zone.crafting.station

import net.bestia.zone.crafting.station.OwnedStationsFixture.Companion.ACCOUNT
import net.bestia.zone.crafting.station.OwnedStationsFixture.Companion.PLAYER_BESTIA
import net.bestia.zone.prop.StructureEntry
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class StationPausesTest {

  private val fixture = OwnedStationsFixture()

  @Test
  fun `whoever is at work there says why it stands still`() {
    val station = fixture.givenStation(tilesAway = 1)
    fixture.workplaces.settle(fixture.world)
    assertEquals(StationPause.NONE, pauseOf(station))

    fixture.work.of(station.id).pause = StationPause.BAG_FULL

    assertEquals(StationPause.BAG_FULL, pauseOf(station))
  }

  @Test
  fun `the station next to the one the master works says that they are busy`() {
    val worked = fixture.givenStation(tilesAway = 1)
    val next = fixture.givenStation(tilesAway = 2)

    fixture.workplaces.turnTo(fixture.world, fixture.master, worked)

    assertEquals(StationPause.NONE, pauseOf(worked))
    assertEquals(StationPause.WORKER_BUSY, pauseOf(next))
  }

  @Test
  fun `a station nobody is at says where its worker is`() {
    val station = fixture.givenStation(tilesAway = 20)
    assertEquals(StationPause.WORKER_AWAY, pauseOf(station))

    fixture.connections.removeSession(ACCOUNT)
    assertEquals(StationPause.WORKER_OFFLINE, pauseOf(station))

    fixture.structures.setTakesAnyCrafter(station.id, true)
    assertEquals(StationPause.NO_FREE_CRAFTER, pauseOf(station))
  }

  @Test
  fun `a station whose bestia is not in the world waits for it, not for the owner`() {
    val station = fixture.givenStation(tilesAway = 1)

    fixture.structures.setWorker(station.id, PLAYER_BESTIA)

    assertEquals(StationPause.WORKER_OFFLINE, pauseOf(station))
  }

  @Test
  fun `an empty queue is not a pause`() {
    val station = fixture.givenStation(tilesAway = 20)

    fixture.emptyQueue(station.id)

    assertEquals(StationPause.NONE, pauseOf(station))
  }

  private fun pauseOf(station: StructureEntry): StationPause {
    return fixture.pauses.of(fixture.world, fixture.now(station.id))
  }
}
