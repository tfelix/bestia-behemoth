package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.EssenceCast
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.stat.ItemStatSheet
import net.bestia.zone.item.stat.ItemStats
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SpecialGearScriptsTest {

  @Test
  fun `the promised effects`() {
    assertEquals(6, wear(MinersLampHelmScript()).glowMetres)
    assertEquals(1.1f, wear(SevenLeaguesBootsScript()).speed, 0.0001f)
    wear(BargainBandScript()).also {
      assertEquals(4, it.shopSharePercent)
      assertEquals(-5, it.expGainPercent)
    }
  }

  @Test
  fun `the procs`() {
    assertEquals(mapOf(StatusEffectId.BLIND to 4), wear(WhisperOfTheVeilScript()).swingStatusChance)
    assertEquals("M_THUNDER_BOLT", wear(TongueOfTheTempestScript()).essenceCasts.single().skill)
    assertEquals("M_HOLY_LIGHT", wear(DawnbringerScript()).essenceCasts.single().skill)
    assertEquals(EssenceCast.Trigger.STRUCK_IN_MELEE, wear(StaffOfTheSeventhEmberScript()).essenceCasts.single().trigger)
    assertEquals(3, wear(HeartwoodCleaverScript()).killHealPercent)
    assertTrue(wear(TreadsOfTheLastStandScript()).knockbackImmune)
    assertEquals(25, wear(HoodOfTheSilentHuntScript()).noticeRangeCutPercent)
  }

  @Test
  fun `the cursed pieces give more and bite back`() {
    wear(WyrmboneGreatswordScript()).also {
      assertEquals(Element.FIRE, it.weaponElement)
      assertEquals(10, it.attackPercent)
      assertEquals(GearBacklash.Bite.Status(StatusEffectId.BURNING, 3.0), it.gearBacklashes.single().bite)
    }
    assertEquals(15, wear(RunebladeScript()).gearBacklashes.single().chancePermille)
    wear(SkyrenderHalberdScript()).also {
      assertEquals(1, it.essenceCasts.size)
      assertEquals(10, it.gearBacklashes.single().chancePermille)
    }
    assertEquals(GearBacklash.Bite.WeaponWear(5), wear(VeinsplitterScript()).gearBacklashes.single().bite)
    wear(RingOfTheHollowKingScript()).also {
      assertEquals(20, it.leechPermille)
      assertEquals(GearBacklash.Bite.ManaLoss(10), it.gearBacklashes.single().bite)
    }
    assertEquals(GearBacklash.Bite.Status(StatusEffectId.BLIND, 2.0), wear(OnyxRingScript()).gearBacklashes.single().bite)
  }

  @Test
  fun `an item naming a script nobody wrote refuses the boot`() {
    val registry = EquipmentScriptRegistry(listOf(StatBonusEquipmentScript(), RunebladeScript()))

    registry.bind(listOf(item("runeblade", "RunebladeScript")))
    assertThrows<IllegalArgumentException> { registry.bind(listOf(item("runeblade", "RuneBladeScript"))) }
  }

  private fun wear(script: EquipmentScript): StatusValueRecalcContext {
    return StatusValueRecalcContext(BASE, baseSpeed = 1f).also {
      script.apply(it, EquipmentSlot.RIGHT_HAND, 0, ItemStats(ItemStatSheet(), emptyList()))
    }
  }

  private fun item(identifier: String, script: String): Item {
    return Item(
      id = 1, identifier = identifier, weight = 1, type = Item.ItemType.EQUIP, script = script,
      equipSlot = EquipmentSlot.RIGHT_HAND, material = ItemMaterial.METAL
    )
  }

  private companion object {
    val BASE = StatusValues(strength = 1, vitality = 1, intelligence = 1, agility = 1, willpower = 1, dexterity = 1)
  }
}
