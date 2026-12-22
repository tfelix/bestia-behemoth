package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.party.PartyRosterPublisher
import net.bestia.zone.party.PartyService
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test

/** A leader on the west node invites a player of the east node, who answers there. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderInvitationTest {

  private lateinit var world: SplitWorld
  private lateinit var leader: PlayerAtTheBorder
  private lateinit var invited: PlayerAtTheBorder
  private var leaderMaster: EntityId = 0L
  private var invitedMaster: EntityId = 0L
  private var partyId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    leader = PlayerAtTheBorder(world)
    invited = PlayerAtTheBorder(world)
    leaderMaster = leader.masterEntityId()
    invitedMaster = invited.masterEntityId()

    invited.putAcrossTheBorder(invitedMaster)
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(invited.accountId) }
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(leader.accountId) == SplitWorld.WEST_NODE_ID }
    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(invited.accountId) == SplitWorld.EAST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    runCatching { world.west.bean<PartyService>().leaveParty(leader.accountId) }
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `the invitation is accepted on the other node and both masters are in the party`() {
    val west = world.west.bean<PartyService>()
    west.createParty(leader.accountId, "invited across")
    val invitation = west.invitePlayerToParty(leader.accountId, invited.masterName).invitation

    partyId = world.east.bean<PartyService>().acceptInvitation(invited.accountId, invitation.invitationId)

    await().atMost(WAIT).until { membersKnownTo(leaderMaster, world.west) == 2 }
    await().atMost(WAIT).until { membersKnownTo(invitedMaster, world.east) == 2 }
  }

  @Test
  @Order(2)
  fun `the roster shows both members with what their own node knows of them`() {
    world.east.bean<PartyRosterPublisher>().request(partyId)

    await().atMost(WAIT).until {
      leader.shown.any { it.hasPartyInfo() && it.partyInfo.memberCount == 2 && it.partyInfo.memberList.all { m -> m.hasOnlineData() } }
    }
  }

  @Test
  @Order(3)
  fun `when the leader ends the party the member on the other node is out of it`() {
    world.west.bean<PartyService>().leaveParty(leader.accountId)

    await().atMost(WAIT).until { membersKnownTo(invitedMaster, world.east) == 0 }
  }

  private fun membersKnownTo(master: EntityId, node: ZoneNode): Int {
    return world.onTick(node) { get(master, PartyMembership::class)?.members?.size ?: 0 }
  }
}
