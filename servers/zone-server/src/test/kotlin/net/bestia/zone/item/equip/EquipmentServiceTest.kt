package net.bestia.zone.item.equip

import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.item.profession.Profession
import net.bestia.zone.item.profession.GearAllowance
import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.item.ecs.itemTemplatesOf
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.persistence.Item
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import net.bestia.zone.item.material.ItemMaterial

class EquipmentServiceTest {

  private val service = EquipmentService(itemTemplatesOf(BOW))

  private val boots = Item(
    id = 4L, identifier = "boots", weight = 8, type = Item.ItemType.EQUIP,
    equipSlot = EquipmentSlot.FOOTGEAR, baseLevel = BOOTS_LEVEL, minLevel = BOOTS_MIN_LEVEL,
    material = ItemMaterial.LEATHER
  )
  private val noviceBoots = Item(
    id = 33L, identifier = "novice_boots", weight = 8, type = Item.ItemType.EQUIP,
    equipSlot = EquipmentSlot.FOOTGEAR, baseLevel = 1, noviceOnly = true,
    material = ItemMaterial.LEATHER
  )
  private val ironCuirass = Item(
    id = 20L, identifier = "iron_cuirass", weight = 650, type = Item.ItemType.EQUIP,
    equipSlot = EquipmentSlot.ARMOR, baseLevel = 1, armorType = ArmorType.HEAVY,
    material = ItemMaterial.METAL
  )
  private val apple = Item(id = 1L, identifier = "apple", weight = 1, type = Item.ItemType.ETC, material = ItemMaterial.FOOD)

  private fun inventoryOf(vararg items: Inventory.Item) = Inventory(items.toMutableList())

  private fun held(item: Item, uniqueId: Long = 77L) =
    Inventory.Item(itemId = item.id, amount = 1, weight = item.weight, uniqueId = uniqueId, stackable = false)

  /**
   * Defaults for the two wearer arguments, so a test that is about a structural rule does not have to say
   * anything about the wearer - and so that adding a third wearer rule touches one line rather than ten.
   */
  private fun check(
    item: Item,
    slot: EquipmentSlot,
    equipment: Equipment = Equipment(EquipmentSlots.ALL),
    inventory: Inventory = inventoryOf(held(item)),
    heldUniqueId: Long = 77L,
    wearerLevel: Int = WELL_ABOVE_ITEM_LEVEL,
    wearerIsNovice: Boolean = true,
    lockedSlots: Set<EquipmentSlot> = emptySet(),
    allowance: GearAllowance? = null,
    canDualWield: Boolean = false,
  ): EquipmentService.Denial? {
    return service.checkEquip(
      equipment, inventory, item, slot, heldUniqueId, wearerLevel, wearerIsNovice, lockedSlots,
      allowance, canDualWield
    )
  }

  @Test
  fun `armor heavier than the master's professions allow is refused`() {
    val hunter = GearAllowance.of(listOf(Profession.HUNTER))
    val knight = GearAllowance.of(listOf(Profession.KNIGHT))

    assertEquals(
      EquipmentService.Denial.NOT_YOUR_PROFESSION,
      check(ironCuirass, EquipmentSlot.ARMOR, wearerIsNovice = false, allowance = hunter)
    )
    assertNull(check(ironCuirass, EquipmentSlot.ARMOR, wearerIsNovice = false, allowance = knight))
  }

  @Test
  fun `a bestia, with no allowance, is limited only by its species`() {
    assertNull(check(ironCuirass, EquipmentSlot.ARMOR, wearerIsNovice = false, allowance = null))
  }

  @Test
  fun `a held item going into an available slot is accepted`() {
    assertNull(check(boots, EquipmentSlot.FOOTGEAR))
  }

  @Test
  fun `a slot a strip skill emptied is refused while it is locked`() {
    assertEquals(
      EquipmentService.Denial.SLOT_STRIPPED,
      check(ironCuirass, EquipmentSlot.ARMOR, lockedSlots = setOf(EquipmentSlot.ARMOR))
    )
  }

  @Test
  fun `a broken item is refused until it is repaired`() {
    val broken = held(boots).apply { maxDurability = 100 }

    assertEquals(
      EquipmentService.Denial.BROKEN,
      check(boots, EquipmentSlot.FOOTGEAR, inventory = inventoryOf(broken))
    )
  }

  @Test
  fun `a slot outside the wearer's mask is refused`() {
    // A species with armor and garment only, no footgear.
    val equipment = Equipment(EquipmentSlots.maskOf(EquipmentSlot.ARMOR, EquipmentSlot.GARMENT))

    assertEquals(
      EquipmentService.Denial.SLOT_NOT_AVAILABLE,
      check(boots, EquipmentSlot.FOOTGEAR, equipment = equipment)
    )
  }

  @Test
  fun `armor heavier than the wearer's species can carry is refused`() {
    val equipment = Equipment(EquipmentSlots.ALL, wearableArmorTypeMask = ArmorType.maskOf(listOf(ArmorType.CLOTH)))

    assertEquals(
      EquipmentService.Denial.ARMOR_TYPE_NOT_WEARABLE,
      check(ironCuirass, EquipmentSlot.ARMOR, equipment = equipment)
    )
  }

  /** Boots here carry no armor type, so they stand for every piece of gear that is not armor. */
  @Test
  fun `gear without an armor type is accepted on a species that wears no armor`() {
    val equipment = Equipment(EquipmentSlots.ALL, wearableArmorTypeMask = 0)

    assertNull(check(boots, EquipmentSlot.FOOTGEAR, equipment = equipment))
  }

  @Test
  fun `an item put into a slot it does not belong in is refused`() {
    assertEquals(
      EquipmentService.Denial.NOT_ALLOWED,
      check(boots, EquipmentSlot.ARMOR)
    )
  }

  @Test
  fun `a non-equipment item is refused`() {
    assertEquals(
      EquipmentService.Denial.NOT_ALLOWED,
      check(apple, EquipmentSlot.ARMOR, inventory = inventoryOf(held(apple, uniqueId = 0L)), heldUniqueId = 0L)
    )
  }

  @Test
  fun `an item the wearer does not hold is refused`() {
    assertEquals(
      EquipmentService.Denial.ITEM_NOT_FOUND,
      check(boots, EquipmentSlot.FOOTGEAR, inventory = inventoryOf())
    )
  }

  @Test
  fun `a wearer below the item's min level is refused`() {
    assertEquals(
      EquipmentService.Denial.LEVEL_TOO_LOW,
      check(boots, EquipmentSlot.FOOTGEAR, wearerLevel = BOOTS_MIN_LEVEL - 1)
    )
  }

  /** Exactly the min level is enough - the table reads as a minimum, not as something to exceed. */
  @Test
  fun `a wearer exactly at the item's min level is accepted`() {
    assertNull(check(boots, EquipmentSlot.FOOTGEAR, wearerLevel = BOOTS_MIN_LEVEL))
  }

  /**
   * An entity with no `Level` component at all reaches the service as level 0, and being unqualified is the
   * safe reading of not knowing.
   */
  @Test
  fun `a wearer of no known level is refused anything above min level one`() {
    assertEquals(
      EquipmentService.Denial.LEVEL_TOO_LOW,
      check(boots, EquipmentSlot.FOOTGEAR, wearerLevel = 0)
    )
  }

  @Test
  fun `an item that is already worn can not be equipped a second time`() {
    val equipment = Equipment(EquipmentSlots.ALL)
    equipment.equip(EquipmentSlot.FOOTGEAR, Equipment.EquippedItem(itemId = boots.id, uniqueId = 77L))

    assertEquals(
      EquipmentService.Denial.ITEM_NOT_FOUND,
      check(boots, EquipmentSlot.FOOTGEAR, equipment = equipment)
    )
  }

  @Test
  fun `novice-only gear on a novice is accepted`() {
    assertNull(check(noviceBoots, EquipmentSlot.FOOTGEAR))
  }

  @Test
  fun `novice-only gear on a specialised wearer is refused`() {
    assertEquals(
      EquipmentService.Denial.NOVICE_ONLY,
      check(noviceBoots, EquipmentSlot.FOOTGEAR, wearerIsNovice = false)
    )
  }

  /** The flag gates only the items that carry it; ordinary gear does not care what its wearer has learned. */
  @Test
  fun `ordinary gear is unaffected by the wearer no longer being a novice`() {
    assertNull(check(boots, EquipmentSlot.FOOTGEAR, wearerIsNovice = false))
  }

  /**
   * What the revalidation sweep asks, and the reason it cannot simply call `checkEquip`: that one refuses an
   * item it finds already worn, which is every item the sweep is there to judge.
   */
  @Test
  fun `the template's min level decides, not the base level or a copy's rolled item level`() {
    assertEquals(
      EquipmentService.Denial.LEVEL_TOO_LOW,
      service.checkStillWearable(boots, wearerLevel = BOOTS_MIN_LEVEL - 1, wearerIsNovice = false)
    )
    // Below the base level, and far below any item level a copy could roll: still wearable.
    assertNull(service.checkStillWearable(boots, wearerLevel = BOOTS_MIN_LEVEL, wearerIsNovice = false))
  }

  @Test
  fun `an accessory fits either accessory slot`() {
    assertNull(check(RING, EquipmentSlot.ACCESSORY_1))
    assertNull(check(RING, EquipmentSlot.ACCESSORY_2))
    assertEquals(EquipmentService.Denial.NOT_ALLOWED, check(RING, EquipmentSlot.HEAD_MID))
  }

  @Test
  fun `checkStillWearable judges a worn item without minding that it is worn`() {
    assertEquals(
      EquipmentService.Denial.NOVICE_ONLY,
      service.checkStillWearable(noviceBoots, WELL_ABOVE_ITEM_LEVEL, wearerIsNovice = false)
    )
    assertNull(service.checkStillWearable(noviceBoots, WELL_ABOVE_ITEM_LEVEL, wearerIsNovice = true))
  }

  @Test
  fun `a two-handed weapon is refused while the left hand holds something`() {
    val equipment = Equipment(EquipmentSlots.ALL)
    equipment.equip(EquipmentSlot.LEFT_HAND, Equipment.EquippedItem(itemId = SHIELD.id, uniqueId = 5L))

    assertEquals(EquipmentService.Denial.HANDS_FULL, check(BOW, EquipmentSlot.RIGHT_HAND, equipment = equipment))
  }

  @Test
  fun `nothing goes into the left hand beside a two-handed weapon`() {
    val equipment = Equipment(EquipmentSlots.ALL)
    equipment.equip(EquipmentSlot.RIGHT_HAND, Equipment.EquippedItem(itemId = BOW.id, uniqueId = 5L))

    assertEquals(EquipmentService.Denial.HANDS_FULL, check(SHIELD, EquipmentSlot.LEFT_HAND, equipment = equipment))
  }

  @Test
  fun `a two-handed weapon goes on when the left hand is free`() {
    assertNull(check(BOW, EquipmentSlot.RIGHT_HAND))
  }

  @Test
  fun `a second weapon goes into the left hand only with Dual Wield`() {
    assertEquals(EquipmentService.Denial.NEEDS_DUAL_WIELD, check(DAGGER, EquipmentSlot.LEFT_HAND))
    assertNull(check(DAGGER, EquipmentSlot.LEFT_HAND, canDualWield = true))
  }

  @Test
  fun `a second weapon stops being wearable once Dual Wield is forgotten`() {
    val stillWearable = { canDualWield: Boolean ->
      service.checkStillWearable(DAGGER, WELL_ABOVE_ITEM_LEVEL, false, slot = EquipmentSlot.LEFT_HAND, canDualWield = canDualWield)
    }

    assertEquals(EquipmentService.Denial.NEEDS_DUAL_WIELD, stillWearable(false))
    assertNull(stillWearable(true))
  }

  @Test
  fun `a two-handed or a ranged weapon never goes into the left hand`() {
    assertEquals(EquipmentService.Denial.NOT_ALLOWED, check(BOW, EquipmentSlot.LEFT_HAND, canDualWield = true))
    assertEquals(EquipmentService.Denial.NOT_ALLOWED, check(SLING, EquipmentSlot.LEFT_HAND, canDualWield = true))
  }

  @Test
  fun `a shield needs no Dual Wield`() {
    assertNull(check(SHIELD, EquipmentSlot.LEFT_HAND))
  }

  private companion object {
    const val BOOTS_LEVEL = 10
    const val BOOTS_MIN_LEVEL = 5

    val DAGGER = Item(
      id = 99L, identifier = "dagger", weight = 10, type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.RIGHT_HAND, weaponType = WeaponType.DAGGER, material = ItemMaterial.METAL
    )
    val SLING = Item(
      id = 100L, identifier = "sling", weight = 10, type = Item.ItemType.EQUIP, equipSlot = EquipmentSlot.RIGHT_HAND,
      weaponType = WeaponType.SLING, ammoType = AmmoType.STONE, attackRange = 5, material = ItemMaterial.LEATHER
    )

    val BOW = Item(
      id = 97L, identifier = "novice_bow", weight = 50, type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.RIGHT_HAND, twoHanded = true, ammoType = AmmoType.ARROW, attackRange = 5,
      material = ItemMaterial.WOOD
    )
    val SHIELD = Item(
      id = 98L, identifier = "shield", weight = 100, type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.LEFT_HAND, material = ItemMaterial.WOOD
    )
    val RING = Item(
      id = 61L, identifier = "gold_ring", weight = 5, type = Item.ItemType.EQUIP,
      equipSlot = EquipmentSlot.ACCESSORY_1, material = ItemMaterial.METAL
    )

    /** High enough that the structural cases never trip the level rule as well. */
    const val WELL_ABOVE_ITEM_LEVEL = 99
  }
}
