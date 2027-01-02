package net.bestia.zone.prop.ecs.construction

import net.bestia.protocol.BuilderComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.crafting.repair.ecs.Repairing
import net.bestia.zone.message.EntitySMSG
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BuilderComponentSMSGTest {

  @Test
  fun `a builder and a mender both name what they work on, and say when they stop`() {
    for (work in listOf(Building(SITE), Repairing(SITE))) {
      val started = deltaOf(work.toEntityMessage(WORKER, removed = false))
      val stopped = deltaOf(work.toEntityMessage(WORKER, removed = true))

      assertEquals(SITE, started.targetEntityId)
      assertEquals(false, started.removed)
      assertEquals(SITE, stopped.targetEntityId)
      assertTrue(stopped.removed)
    }
  }

  private fun deltaOf(message: EntitySMSG): BuilderComponentSMSGProto.BuilderComponentSMSG {
    val update = StateBatchSmsgProto.EntityUpdate.newBuilder()
    message.writeTo(update)
    return update.getComponents(0).builder
  }

  private companion object {
    const val WORKER = 5L
    const val SITE = 9L
  }
}
