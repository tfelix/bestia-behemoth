package net.bestia.zone.party.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.identity.ecs.PartyExpShare
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PartyMemberBeaconSystemTest {

  /** Account id to the master it plays. Every master here belongs to the account of the same id. */
  private val playing = HashMap<Long, Long>()
  private val sessions = mockk<ConnectionInfoService> {
    every { isPlaying(any(), any()) } answers { playing[firstArg()] == secondArg<Long>() }
    every { isPlayingAnywhere(any(), any()) } answers { playing[firstArg()] == secondArg<Long>() }
  }
  private val world = testWorld(systems = listOf(PartyMemberBeaconSystem(sessions)))

  @Test
  fun `the other members being played hear where a master stands`() {
    val first = master(1, x = 10, party = setOf(1, 2, 3))
    master(2, x = 0, party = setOf(1, 2, 3))
    master(3, x = 0, party = setOf(1, 2, 3), isPlayed = false)

    pulse()

    val beacon = beaconOf(first)
    assertEquals(Vec3L(10, 0, 0), beacon.position)
    assertEquals(1L, beacon.masterId)
    assertEquals(setOf(2L), beacon.audience)
  }

  @Test
  fun `a bestia is heard as belonging to its master`() {
    master(1, x = 0, party = setOf(1, 2))
    master(2, x = 0, party = setOf(1, 2))
    val bestia = bestia(ownerId = 1, x = 300)

    pulse()

    val beacon = beaconOf(bestia)
    assertEquals(Vec3L(300, 0, 0), beacon.position)
    assertEquals(1L, beacon.masterId)
    assertEquals(setOf(2L), beacon.audience)
  }

  @Test
  fun `nobody hears a master in no party`() {
    val loner = master(1, x = 0, party = null)

    pulse()

    assertEquals(emptySet(), beaconOf(loner).audience)
  }

  @Test
  fun `a few steps are no news, a few metres are`() {
    val first = master(1, x = 0, party = setOf(1, 2))
    master(2, x = 0, party = setOf(1, 2))
    pulse()
    beaconOf(first).clearDirty()

    moveTo(first, 3)
    pulse()
    assertFalse(beaconOf(first).isDirty())

    moveTo(first, 4)
    pulse()
    assertTrue(beaconOf(first).isDirty())
  }

  @Test
  fun `a member coming online hears every beacon of the party again`() {
    val standingStill = master(1, x = 0, party = setOf(1, 2))
    master(2, x = 0, party = setOf(1, 2), isPlayed = false)
    pulse()
    beaconOf(standingStill).clearDirty()

    playing[2] = 2
    pulse()

    assertTrue(beaconOf(standingStill).isDirty())
    assertEquals(setOf(2L), beaconOf(standingStill).audience)
  }

  private fun master(masterId: Long, x: Long, party: Set<Long>?, isPlayed: Boolean = true): EntityId {
    if (isPlayed) {
      playing[masterId] = masterId
    }

    return world.createEntity { id ->
      add(id, Account(masterId))
      add(id, Master(masterId))
      add(id, Position(x, 0, 0))
      add(id, PartyMemberBeacon())
      if (party != null) {
        val members = party.mapTo(HashSet()) { PartyMembership.Member(accountId = it, masterId = it) }
        add(id, PartyMembership(PARTY, members, PartyExpShare.EACH_TAKE))
      }
    }
  }

  private fun bestia(ownerId: Long, x: Long): EntityId {
    return world.createEntity { id ->
      add(id, Account(ownerId))
      add(id, OwnedBestia(masterId = ownerId, playerBestiaId = 8L))
      add(id, Position(x, 0, 0))
      add(id, PartyMemberBeacon())
    }
  }

  private fun moveTo(id: EntityId, x: Long) {
    world.modify(id) { get(it, Position::class)!!.x = x }
  }

  private fun beaconOf(id: EntityId): PartyMemberBeacon {
    return world.read { get(id, PartyMemberBeacon::class)!! }
  }

  private fun pulse() {
    repeat(2) { world.tick(1f) }
  }

  private companion object {
    const val PARTY = 7L
  }
}
