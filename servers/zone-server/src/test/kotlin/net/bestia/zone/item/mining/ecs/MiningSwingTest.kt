package net.bestia.zone.item.mining.ecs

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.battle.ecs.skill.CastingComponentSMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.mining.PickaxeMining
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MiningSwingTest {

  @Test
  fun `bystanders are told that it is mining and which voxel was clicked`() {
    val clicked = Vec3L(10, 20, 30)
    val swing = MiningSwing(accountId = 1, ball = PickaxeMining.ballAt(clicked), totalSeconds = 2f)

    val message = swing.toEntityMessage(5L, removed = false) as CastingComponentSMSG

    assertEquals(CastWork.CAST_WORK_MINING, message.work)
    assertEquals(clicked, message.targetPosition)
  }
}
