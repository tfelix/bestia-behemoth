package net.bestia.zone.cluster.watch

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.relay.RelayMessage
import net.bestia.zone.entity.VanishEntitySMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.message.SMSG
import net.bestia.zone.message.StateBatchSMSG
import net.bestia.zone.movement.ecs.PositionSMSG
import net.bestia.zone.world.stream.ChunkPatchSMSG
import kotlin.test.Test
import kotlin.test.assertEquals

class ShownEntitiesTest {

  private val sut = ShownEntities()

  @Test
  fun `an entity an owner tells of is shown until that owner tells it vanished`() {
    sut.record(OWNER, framesFor(ACCOUNT, OTHER_ACCOUNT, message = batchOf(appears(BLOB), appears(WOLF))))
    sut.record(OWNER, framesFor(ACCOUNT, message = batchOf(vanishes(WOLF))))

    assertEquals(mapOf(ACCOUNT to setOf(BLOB), OTHER_ACCOUNT to setOf(BLOB, WOLF)), sut.takeOf(OWNER))
  }

  @Test
  fun `what was taken counts as not shown`() {
    sut.record(OWNER, framesFor(ACCOUNT, message = batchOf(appears(BLOB))))
    sut.takeOf(OWNER)

    assertEquals(emptyMap(), sut.takeOf(OWNER))
  }

  @Test
  fun `each owner has its own entities`() {
    sut.record(OWNER, framesFor(ACCOUNT, message = batchOf(appears(BLOB))))
    sut.record(OTHER_OWNER, framesFor(ACCOUNT, message = batchOf(appears(WOLF))))

    assertEquals(mapOf(ACCOUNT to setOf(WOLF)), sut.takeOf(OTHER_OWNER))
  }

  @Test
  fun `a frame without entity state shows nothing`() {
    val patch = ChunkPatchSMSG.of(ChunkPos(1, 2, 0), fromRevision = 1, toRevision = 2, edits = longArrayOf(5L))

    sut.record(OWNER, framesFor(ACCOUNT, message = patch))

    assertEquals(emptyMap(), sut.takeOf(OWNER))
  }

  @Test
  fun `an account that is gone was shown nothing`() {
    sut.record(OWNER, framesFor(ACCOUNT, OTHER_ACCOUNT, message = batchOf(appears(BLOB))))

    sut.forget(ACCOUNT)

    assertEquals(mapOf(OTHER_ACCOUNT to setOf(BLOB)), sut.takeOf(OWNER))
  }

  private fun framesFor(vararg accountIds: Long, message: SMSG): RelayMessage.ToClients {
    return RelayMessage.ToClients(accountIds, listOf(message.toBnetEnvelope().toByteArray()), skipBusy = false)
  }

  private fun batchOf(vararg updates: EntityUpdate): StateBatchSMSG {
    return StateBatchSMSG(serverTick = 7, updates.toList())
  }

  private fun appears(entityId: Long): EntityUpdate {
    return EntityUpdate(entityId, listOf(PositionSMSG(entityId, Vec3L(1, 2, 3))))
  }

  private fun vanishes(entityId: Long): EntityUpdate {
    return EntityUpdate(entityId, listOf(VanishEntitySMSG(entityId, VanishEntitySMSG.VanishKind.GONE)))
  }

  private companion object {
    const val OWNER = 32
    const val OTHER_OWNER = 33
    const val ACCOUNT = 7L
    const val OTHER_ACCOUNT = 8L
    const val BLOB = 1001L
    const val WOLF = 1002L
  }
}
