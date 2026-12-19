package net.bestia.zone.cluster.harness

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.GroupChat
import net.bestia.zone.chat.WhisperChat
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.identity.ecs.PartyMembership
import net.bestia.zone.party.PartyAudience
import net.bestia.zone.party.PartyService
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import kotlin.test.Test
import kotlin.test.assertEquals

/** Two members of one party: the leader plays on the west node, far from the border, the other on the east node. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderPartyTest {

  private lateinit var world: SplitWorld
  private lateinit var leader: PlayerAtTheBorder
  private lateinit var member: PlayerAtTheBorder
  private var memberMaster: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SplitWorld()
    leader = PlayerAtTheBorder(world)
    member = PlayerAtTheBorder(world, isSecond = true)
    memberMaster = member.masterEntityId()

    val parties = world.west.bean<PartyService>()
    parties.createParty(leader.accountId, "border")
    val invitation = parties.invitePlayerToParty(leader.accountId, MEMBER_NAME).invitation
    parties.acceptInvitation(member.accountId, invitation.invitationId)
    await().atMost(WAIT).until { world.onTick(world.west) { get(memberMaster, PartyMembership::class)?.members?.size == 2 } }

    member.putAcrossTheBorder(memberMaster)
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(member.accountId) }
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(leader.accountId) == SplitWorld.WEST_NODE_ID }
    await().atMost(WAIT).until { world.west.bean<PlayersOfOtherNodes>().nodeOf(member.accountId) == SplitWorld.EAST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    // The owner leaves, so the party is gone from the database other test classes share.
    runCatching { world.west.bean<PartyService>().leaveParty(leader.accountId) }
    world.close()
  }

  @Test
  fun `the leader hears the health of the member on the other node`() {
    world.onTick(world.east) { get(memberMaster, Health::class)!!.current = 3 }

    await().atMost(WAIT).until { leader.wasToldHealthOf(memberMaster, 3) }
  }

  @Test
  fun `party chat written on one node is read on the other`() {
    val east = world.east.bean<PartyAudience>().of(member.accountId)!!
    world.east.bean<GroupChat>().deliver(ChatType.PARTY, MEMBER_NAME, "from the east", east)
    await().atMost(WAIT).until { leader.shown.any { it.hasChatSmsg() && it.chatSmsg.text == "from the east" } }

    val west = world.west.bean<PartyAudience>().of(leader.accountId)!!
    world.west.bean<GroupChat>().deliver(ChatType.PARTY, LEADER_NAME, "from the west", west)
    await().atMost(WAIT).until { member.toldByTheWestNode().any { it is ChatSMSG && it.text == "from the west" } }
  }

  @Test
  fun `a whisper finds a player of the other node`() {
    val delivered = TransactionTemplate(world.east.bean<PlatformTransactionManager>()).execute {
      val writer = world.east.bean<MasterRepository>().findByName(MEMBER_NAME)!!
      world.east.bean<WhisperChat>().deliver(writer, LEADER_NAME, "psst")
    }

    assertEquals(true, delivered)
    await().atMost(WAIT).until { leader.shown.any { it.hasChatSmsg() && it.chatSmsg.text == "psst" } }
  }

  private companion object {
    const val LEADER_NAME = "player1"
    const val MEMBER_NAME = "player2"
  }
}
