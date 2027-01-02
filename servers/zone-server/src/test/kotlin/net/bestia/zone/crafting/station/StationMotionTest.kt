package net.bestia.zone.crafting.station

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.entity.StaticEntityKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StationMotionTest {

  @Test
  fun `a craft looks like what its station is for, and like handiwork without one`() {
    assertEquals(CastWork.CAST_WORK_SMITHING, StationMotion.of(StaticEntityKind.FORGE))
    assertEquals(CastWork.CAST_WORK_COOKING, StationMotion.of(StaticEntityKind.CAMPFIRE))
    assertEquals(CastWork.CAST_WORK_HANDIWORK, StationMotion.of(null))
  }
}
