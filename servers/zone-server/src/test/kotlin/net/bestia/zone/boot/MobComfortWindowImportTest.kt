package net.bestia.zone.boot

import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.GoreStyle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MobComfortWindowImportTest {

  private fun dto(comfortMin: Double?, comfortMax: Double?): MobImporterBootRunner.MobYmlDto {
    return MobImporterBootRunner.MobYmlDto(
      id = 1, identifier = "snowcap", levelMin = 1, levelMax = 3, health = 10, mana = 5, experience = 4,
      loot = emptyList(), kind = BestiaKind.BEAST, gore = GoreStyle.NONE, name = "Snowcap", moveSpeed = 4f,
      comfortMin = comfortMin, comfortMax = comfortMax
    )
  }

  @Test
  fun `a comfort window is read as authored`() {
    val snowcap = dto(-45.0, 8.0)

    assertEquals(-45.0, snowcap.comfortMin)
    assertEquals(8.0, snowcap.comfortMax)
  }

  @Test
  fun `half a comfort window is refused`() {
    assertThrows<IllegalArgumentException> { dto(-45.0, null) }
  }

  @Test
  fun `an inverted comfort window is refused`() {
    assertThrows<IllegalArgumentException> { dto(8.0, -45.0) }
  }
}
