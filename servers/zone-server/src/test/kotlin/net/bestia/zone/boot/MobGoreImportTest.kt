package net.bestia.zone.boot

import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.GoreStyle
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MobGoreImportTest {

  private fun dto(gore: GoreStyle, colour: String? = null): MobImporterBootRunner.MobYmlDto {
    return MobImporterBootRunner.MobYmlDto(
      id = 1, identifier = "rat", levelMin = 1, levelMax = 3, health = 10, mana = 5, experience = 4,
      loot = emptyList(), kind = BestiaKind.BEAST, gore = gore, goreColour = colour, name = "Rat", moveSpeed = 4f
    )
  }

  @Test
  fun `only a body full of red blood leaves blood on the ground`() {
    assertTrue(dto(GoreStyle.FLESH).leavesBlood)
    assertFalse(dto(GoreStyle.FLESH, colour = "#a3bf3c").leavesBlood, "green blood")
    assertFalse(dto(GoreStyle.SLIME).leavesBlood)
    assertFalse(dto(GoreStyle.MACHINE).leavesBlood)
    assertFalse(dto(GoreStyle.BRITTLE).leavesBlood)
    assertFalse(dto(GoreStyle.NONE).leavesBlood)
  }

  @Test
  fun `a colour that is not #rrggbb is refused`() {
    assertThrows<IllegalArgumentException> { dto(GoreStyle.SLIME, colour = "pink") }
  }
}
