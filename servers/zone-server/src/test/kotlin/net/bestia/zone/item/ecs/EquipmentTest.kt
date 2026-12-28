package net.bestia.zone.item.ecs

import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class EquipmentTest {

  private val helmet = Equipment.EquippedItem(itemId = 87, uniqueId = 7)
  private val equipment = Equipment(availableSlotMask = EquipmentSlots.ALL)

  @Test
  fun `worn gear is the same instance until a worn item changes`() {
    equipment.equip(EquipmentSlot.HEAD_UPPER, helmet)
    val worn = equipment.getWorn()

    equipment.setQuiver(listOf(1L))
    equipment.unequip(EquipmentSlot.ARMOR)
    assertSame(worn, equipment.getWorn())

    equipment.replace(EquipmentSlot.HEAD_UPPER, helmet.copy(upgradeLevel = 1))
    assertNotSame(worn, equipment.getWorn())
  }

  @Test
  fun `worn gear that was handed out stays as it was`() {
    equipment.equip(EquipmentSlot.HEAD_UPPER, helmet)
    val worn = equipment.getWorn()

    equipment.equip(EquipmentSlot.ARMOR, Equipment.EquippedItem(itemId = 88, uniqueId = 8))
    equipment.replace(EquipmentSlot.HEAD_UPPER, helmet.copy(upgradeLevel = 1))
    equipment.unequip(EquipmentSlot.HEAD_UPPER)

    assertEquals(mapOf(EquipmentSlot.HEAD_UPPER to helmet), worn)
    assertEquals(setOf(EquipmentSlot.ARMOR), equipment.getWorn().keys)
  }
}
