package net.bestia.zone.message

import net.bestia.zone.ecs.core.Ghost
import io.mockk.mockk
import net.bestia.protocol.EnvelopeProto
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.aoi.RecordingEntityVisibility
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.world.stream.InterestRecipients
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class OutMessageProcessorTest {

  private val world = testWorld()
  private val visibility = RecordingEntityVisibility()
  private val sessions = ConnectionInfoService()

  private val entityPositions = EntityAOIService()
  private val playerPositions = ActivePlayerAOIService()

  private val sent = mutableListOf<Pair<Long, SMSG>>()
  private val toldToOwner = mutableListOf<Pair<Int, Long>>()
  private val handler = object : OutMessageHandler {
    override fun sendMessage(playerId: Long, outMessage: SMSG) {
      sent.add(playerId to outMessage)
    }
  }

  /** Off the tick the outbox takes nothing, so every send goes straight to the handler. */
  private val processor = OutMessageProcessor(
    recipients = InterestRecipients(EntityAudience(visibility, sessions), entityPositions, playerPositions, mockk(relaxed = true)),
    outMessageHandler = handler,
    outbox = TickOutbox(handler),
    aboutGhosts = { ownerNodeId, entityId, _ -> toldToOwner += ownerNodeId to entityId },
  )

  private val event = object : SMSG {
    override fun toBnetEnvelope(): EnvelopeProto.Envelope = EnvelopeProto.Envelope.getDefaultInstance()
  }

  @Test
  fun `an event goes to the accounts that see the entity`() {
    val mob = world.createEntity { }
    visibility.observers[mob] = setOf(WATCHER, OTHER_WATCHER)

    processor.sendToObserversOf(world, mob, event)

    assertEquals(setOf(WATCHER, OTHER_WATCHER), sent.map { it.first }.toSet())
    sent.forEach { (_, message) -> assertSame(event, message) }
  }

  @Test
  fun `an event about the copy of another node's entity goes to that node and to nobody here`() {
    val ghost = world.createEntity { id -> add(id, Ghost(ownerNodeId = 32)) }
    visibility.observers[ghost] = setOf(WATCHER)

    processor.sendToObserversOf(world, ghost, event)

    assertEquals(listOf(32 to ghost), toldToOwner)
    assertEquals(emptyList(), sent)
  }

  @Test
  fun `a player hears about its own entity even before it holds the chunk`() {
    val player = world.createEntity { id ->
      add(id, Account(OWNER))
      add(id, Master(MASTER_ID))
    }
    sessions.activateSession(OWNER, MASTER_ID, player)
    visibility.observers[player] = setOf(WATCHER)

    processor.sendToObserversOf(world, player, event)

    assertEquals(setOf(WATCHER, OWNER), sent.map { it.first }.toSet())
  }

  @Test
  fun `a damage number goes to who stands near and to who has part in it`() {
    val attacker = playedMaster(OWNER)
    val mob = world.createEntity { }
    entityPositions.setEntityPosition(mob, Vec3L(1000, 1000, 10))
    playerPositions.setEntityPosition(OWNER, Vec3L(1000, 1150, 10))
    playerPositions.setEntityPosition(WATCHER, Vec3L(1064, 1000, 90))
    playerPositions.setEntityPosition(OTHER_WATCHER, Vec3L(1065, 1000, 10))
    visibility.observers[mob] = setOf(OWNER, WATCHER, OTHER_WATCHER, WATCHER_ON_OTHER_NODE)

    processor.sendToObserversOf(world, mob, damage(mob, attacker))
    assertEquals(setOf(OWNER, WATCHER, WATCHER_ON_OTHER_NODE), sent.map { it.first }.toSet())

    sent.clear()
    processor.sendToObserversOf(world, mob, event)
    assertEquals(4, sent.size, "anything that is not only an effect still reaches every observer")
  }

  @Test
  fun `the player of the one that is hit sees the number from any distance`() {
    val victim = playedMaster(OWNER)
    entityPositions.setEntityPosition(victim, Vec3L(0, 0, 0))
    playerPositions.setEntityPosition(OWNER, Vec3L(9000, 0, 0))

    processor.sendToObserversOf(world, victim, damage(victim, sourceEntityId = 0))

    assertEquals(listOf(OWNER), sent.map { it.first })
  }

  private fun playedMaster(accountId: Long): Long {
    val entityId = world.createEntity { id ->
      add(id, Account(accountId))
      add(id, Master(MASTER_ID))
    }
    sessions.activateSession(accountId, MASTER_ID, entityId)

    return entityId
  }

  private fun damage(entityId: Long, sourceEntityId: Long): SMSG {
    return DamageEntitySMSG(
      entityId = entityId,
      sourceEntityId = sourceEntityId,
      attackId = 1,
      damage = 5,
      div = 1,
      skillLevel = 1,
      type = DamageEntitySMSG.DamageType.NORMAL,
    )
  }

  private companion object {
    const val WATCHER_ON_OTHER_NODE = 4L
    const val OWNER = 1L
    const val WATCHER = 2L
    const val OTHER_WATCHER = 3L
    const val MASTER_ID = 7L
  }
}
