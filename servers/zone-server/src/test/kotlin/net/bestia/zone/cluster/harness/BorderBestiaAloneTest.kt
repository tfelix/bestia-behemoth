package net.bestia.zone.cluster.harness

import java.time.Duration
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.protocol.GetSelfProto.GetSelfCMSG
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.protocol.SelectActiveEntityProto.SelectActiveEntity
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.control.ActiveEntitySMSG
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.SelfSMSG
import net.bestia.zone.session.ClientInbound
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
import kotlin.test.assertEquals

/** A master that stays on the west node while one of its bestias, which nobody drives, steps onto the east node. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderBestiaAloneTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var bestia: EntityId = 0L

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    bestia = ownedInTheWest().first()
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  @Order(1)
  fun `the bestia lives on the east node and the master is still played in the west`() {
    player.holdStill(bestia)
    player.putAcrossTheBorder(bestia)

    await().atMost(WAIT).until { world.onTick(world.east) { isAlive(bestia) && !isGhost(bestia) } }
    assertEquals(false, bestia in ownedInTheWest())
    assertEquals(true, world.west.bean<ConnectionInfoService>().hasActiveSession(player.accountId))
  }

  @Test
  @Order(2)
  fun `it stays in the list of its master`() {
    // Asked again each time: a node under load may answer the other one too late, and the list then names no entity.
    await().atMost(WAIT).pollInterval(Duration.ofSeconds(3)).until {
      send(Envelope.newBuilder().setGetSelf(GetSelfCMSG.getDefaultInstance()))
      Thread.sleep(500)
      player.toldByTheWestNode().any { it is SelfSMSG && it.availableBestias.any { listed -> listed.entityId == bestia } }
    }
  }

  @Test
  @Order(3)
  fun `selecting it takes the session to the east node, and the master stays in the west`() {
    val master = player.masterEntityId()

    select(bestia)

    val east = world.east.bean<ConnectionInfoService>()
    await().atMost(WAIT).until { east.hasActiveSession(player.accountId) }
    assertEquals(bestia, east.getActiveEntityId(player.accountId))
    assertEquals(master, east.getSelectedMasterEntityId(player.accountId))
    assertEquals(false, world.west.bean<ConnectionInfoService>().hasActiveSession(player.accountId))
    await().atMost(WAIT).until { player.shown.any { it.hasActiveEntity() && it.activeEntity.entityId == bestia } }
    await().atMost(WAIT).until { world.onTick(world.east) { has(bestia, ActivePlayer::class) && has(bestia, PlayerControlled::class) } }
    await().atMost(WAIT).until { world.onTick(world.west) { isAlive(master) && !isGhost(master) && !has(master, ActivePlayer::class) } }
  }

  @Test
  @Order(4)
  fun `the east node holds a copy of the master with what it knows`() {
    val master = player.masterEntityId()

    await().atMost(WAIT).until { world.onTick(world.east) { isGhost(master) && has(master, KnownSkills::class) && has(master, Inventory::class) } }
    assertEquals(master, world.onTick(world.east) { world.east.bean<MasterEntityResolver>().masterEntityOf(this, bestia) })
  }

  @Test
  @Order(5)
  fun `selecting the master again takes the session back`() {
    val master = player.masterEntityId()

    select(master)

    val west = world.west.bean<ConnectionInfoService>()
    await().atMost(WAIT).until { west.hasActiveSession(player.accountId) }
    assertEquals(master, west.getActiveEntityId(player.accountId))
    assertEquals(false, world.east.bean<ConnectionInfoService>().hasActiveSession(player.accountId))
    await().atMost(WAIT).until { world.onTick(world.west) { has(master, ActivePlayer::class) } }
    await().atMost(WAIT).until { world.onTick(world.east) { !has(bestia, ActivePlayer::class) && !has(bestia, PlayerControlled::class) } }
    await().atMost(WAIT).until { ActiveEntitySMSG(master) in player.toldByTheWestNode() }
  }

  @Test
  @Order(6)
  fun `an entity no node holds leaves the session where it is and tells the player`() {
    select(NOBODYS)

    await().atMost(WAIT).until { OperationErrorSMSG(OpError.SELECT_BESTIA_TOO_FAR) in player.toldByTheWestNode() }
    val west = world.west.bean<ConnectionInfoService>()
    await().atMost(WAIT).until { west.hasActiveSession(player.accountId) }
    assertEquals(player.masterEntityId(), west.getActiveEntityId(player.accountId))
  }

  @Test
  @Order(7)
  fun `back in the west it is the session's again`() {
    player.putWestOfTheBorder(bestia, from = world.east)

    await().atMost(WAIT).until { bestia in ownedInTheWest() }
  }

  private fun select(entityId: EntityId) {
    // The node lets an account ask for another node once a second.
    Thread.sleep(1_100)
    send(Envelope.newBuilder().setSelectActiveEntity(SelectActiveEntity.newBuilder().setEntityId(entityId)))
  }

  private fun send(envelope: Envelope.Builder) {
    world.west.bean<ClientInbound>().received(player.accountId, envelope.build())
  }

  private fun ownedInTheWest(): Set<EntityId> {
    val sessions = world.west.bean<ConnectionInfoService>()

    return sessions.getOwnedEntitiesByMaster(player.accountId, sessions.getMasterId(player.accountId)).mapTo(HashSet()) { it.entityId }
  }

  private companion object {
    const val NOBODYS = 987_654_321L
  }
}
