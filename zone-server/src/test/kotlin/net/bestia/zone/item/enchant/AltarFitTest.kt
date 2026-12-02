package net.bestia.zone.item.enchant

import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.material.ItemMaterial
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AltarFitTest {

  @Test
  fun `a weapon enchantment takes a sword but not a hatchet, which is a tool`() {
    assertTrue(AltarFit.WEAPON.admits(gear(EquipmentSlot.RIGHT_HAND, weapon = WeaponType.SWORD)))
    val hatchet = gear(EquipmentSlot.RIGHT_HAND, weapon = WeaponType.AXE, tool = ToolKind.FELLING)
    assertFalse(AltarFit.WEAPON.admits(hatchet))
  }

  @Test
  fun `a tool enchantment takes a hatchet but not a pickaxe`() {
    assertTrue(AltarFit.TOOL.admits(gear(EquipmentSlot.RIGHT_HAND, tool = ToolKind.FELLING)))
    assertFalse(AltarFit.TOOL.admits(gear(EquipmentSlot.RIGHT_HAND, tool = ToolKind.MINING)))
  }

  @Test
  fun `a shield is the left hand without a weapon, and a torch takes nothing`() {
    assertTrue(AltarFit.SHIELD.admits(gear(EquipmentSlot.LEFT_HAND)))
    assertFalse(AltarFit.SHIELD.admits(gear(EquipmentSlot.LEFT_HAND, weapon = WeaponType.DAGGER)))
    assertFalse(AltarFit.ANY_GEAR.admits(gear(EquipmentSlot.LIGHT_SOURCE)))
  }

  @Test
  fun `a spell enchantment takes a staff, a wand or a tome only`() {
    assertTrue(AltarFit.CASTER_WEAPON.admits(gear(EquipmentSlot.RIGHT_HAND, weapon = WeaponType.WAND)))
    assertFalse(AltarFit.CASTER_WEAPON.admits(gear(EquipmentSlot.RIGHT_HAND, weapon = WeaponType.SWORD)))
  }

  private fun gear(
    slot: EquipmentSlot,
    weapon: WeaponType? = null,
    tool: ToolKind? = null,
  ): ItemTemplateRegistry.Template {
    return ItemTemplateRegistry.Template(
      id = 1, baseLevel = 1, weight = 1, stackable = false, maxDurability = 0, material = ItemMaterial.METAL,
      weaponType = weapon, toolKind = tool, equipSlot = slot,
    )
  }
}
