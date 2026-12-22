package net.bestia.zone.battle.damage

import net.bestia.protocol.SkillFxSMSGProto.SkillFxMoment
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SkillFxSMSGTest {

  @Test
  fun `a cast and a strike reach the wire with who, what and where`() {
    val cast = SkillFxSMSG(7L, 2056L, 3, targetEntityId = 9L, Vec3L(-4, 5, 6), SkillFxSMSG.Moment.RESOLVED)

    val wire = cast.toBnetEnvelope().skillFx
    assertEquals(listOf(7L, 9L), listOf(wire.sourceEntityId, wire.targetEntityId))
    assertEquals(2056 to 3, wire.skillId to wire.skillLevel)
    assertEquals(Triple(-4L, 5L, 6L), Triple(wire.at.x, wire.at.y, wire.at.z))
    assertEquals(SkillFxMoment.SKILL_RESOLVED, wire.moment)

    val strike = cast.copy(targetEntityId = null, moment = SkillFxSMSG.Moment.STRUCK).toBnetEnvelope().skillFx
    assertEquals(0L, strike.targetEntityId)
    assertEquals(SkillFxMoment.SKILL_STRUCK, strike.moment)
  }
}
