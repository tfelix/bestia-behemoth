package net.bestia.zone.item.persistence

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.item.equip.EquipmentSlot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import net.bestia.zone.item.material.ItemMaterial

class ItemTest {

  @Test
  fun `USABLE item without a script throws`() {
    assertThrows<IllegalArgumentException> {
      Item(
        id = 1,
        identifier = "apple",
        weight = 1,
        type = Item.ItemType.USABLE,
        script = null,
        material = ItemMaterial.FOOD
      )
    }
  }

  @Test
  fun `USABLE item with a script is valid`() {
    val item = Item(
      id = 1,
      identifier = "apple",
      weight = 1,
      type = Item.ItemType.USABLE,
      script = "AppleScript",
      material = ItemMaterial.FOOD
    )

    assertEquals("AppleScript", item.script)
  }

  @Test
  fun `ETC item without a script is valid`() {
    val item = Item(
      id = 2,
      identifier = "jelly",
      weight = 1,
      type = Item.ItemType.ETC,
      material = ItemMaterial.FOOD
    )

    assertEquals(null, item.script)
  }

  @Test
  fun `description is optional`() {
    val item = Item(
      id = 3,
      identifier = "small_health_potion",
      weight = 1,
      type = Item.ItemType.USABLE,
      script = "SmallHealthPotionScript",
      description = "Heals a small amount of health.",
      material = ItemMaterial.GLASS
    )

    assertEquals("Heals a small amount of health.", item.description)
  }

  @Test
  fun `an armor type on an item that is not equipment throws`() {
    assertThrows<IllegalArgumentException> {
      Item(
        id = 2,
        identifier = "jelly",
        weight = 1,
        type = Item.ItemType.ETC,
        armorType = ArmorType.CLOTH,
        material = ItemMaterial.FOOD
      )
    }
  }

  @Test
  fun `AMMO without an ammo type throws`() {
    assertThrows<IllegalArgumentException> {
      Item(id = 4, identifier = "arrow", weight = 1, type = Item.ItemType.AMMO, material = ItemMaterial.WOOD)
    }
  }

  @Test
  fun `an element on anything but ammo throws`() {
    assertThrows<IllegalArgumentException> {
      Item(
        id = 2,
        identifier = "jelly",
        weight = 1,
        type = Item.ItemType.ETC,
        element = Element.FIRE,
        material = ItemMaterial.FOOD
      )
    }
  }

  @Test
  fun `ammo cannot carry a level 2 element`() {
    assertThrows<IllegalArgumentException> {
      Item(
        id = 4,
        identifier = "arrow",
        weight = 1,
        type = Item.ItemType.AMMO,
        ammoType = AmmoType.ARROW,
        element = Element.FIRE_2,
        material = ItemMaterial.WOOD
      )
    }
  }

  @Test
  fun `thrown ammo carries its own attack-range, and only thrown ammo may`() {
    thrown(attackRange = 8)

    assertThrows<IllegalArgumentException> { thrown(attackRange = null) }
    assertThrows<IllegalArgumentException> {
      Item(
        id = 4, identifier = "arrow", weight = 1, type = Item.ItemType.AMMO, ammoType = AmmoType.ARROW, attackRange = 8,
        material = ItemMaterial.WOOD
      )
    }
  }

  @Test
  fun `nothing is a THROWN weapon, and no weapon fires THROWN`() {
    assertThrows<IllegalArgumentException> {
      Item(
        id = 5, identifier = "knife", weight = 20, type = Item.ItemType.EQUIP, equipSlot = EquipmentSlot.RIGHT_HAND,
        weaponType = WeaponType.THROWN, material = ItemMaterial.METAL
      )
    }
    assertThrows<IllegalArgumentException> {
      Item(
        id = 6, identifier = "launcher", weight = 20, type = Item.ItemType.EQUIP, equipSlot = EquipmentSlot.RIGHT_HAND,
        ammoType = AmmoType.THROWN, attackRange = 8, material = ItemMaterial.METAL
      )
    }
  }

  @Test
  fun `only a single returning piece of ammo wears`() {
    thrown(attackRange = 13, stackable = false, maxDurability = 380)

    assertThrows<IllegalArgumentException> { thrown(attackRange = 13, maxDurability = 380) }
  }

  private fun thrown(attackRange: Int?, stackable: Boolean = true, maxDurability: Int = 0): Item {
    return Item(
      id = 7,
      identifier = "throwing_knife",
      weight = 20,
      type = Item.ItemType.AMMO,
      stackable = stackable,
      maxDurability = maxDurability,
      ammoType = AmmoType.THROWN,
      attackRange = attackRange,
      material = ItemMaterial.METAL
    )
  }
}
