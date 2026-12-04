package net.bestia.zone.item.equip

import net.bestia.zone.battle.ammo.AmmoType
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import org.springframework.stereotype.Component

/**
 * Thrown ammo and a weapon in hand exclude each other: a quiver with thrown ammo in it takes the weapons off, and
 * putting a weapon on takes the thrown ammo out of the quiver. Whichever the player did last wins.
 */
@Component
class ThrowingHands(
  private val templates: ItemTemplateRegistry,
) {

  fun throws(quiver: List<Long>): Boolean {
    return quiver.any(::isThrown)
  }

  fun isThrown(itemId: Long): Boolean {
    return templates.templateOf(itemId)?.ammoType == AmmoType.THROWN
  }

  /** The hands holding a weapon: the right one, and the left one unless it holds a shield or a tome. */
  fun weaponSlots(equipment: Equipment): List<EquipmentSlot> {
    val leftWeapon = equipment.get(EquipmentSlot.LEFT_HAND)
      ?.let { templates.templateOf(it.itemId)?.weaponType }
      ?.takeUnless { it.isOffHand }

    return listOfNotNull(
      EquipmentSlot.RIGHT_HAND.takeIf { equipment.get(it) != null },
      EquipmentSlot.LEFT_HAND.takeIf { leftWeapon != null },
    )
  }

  /** Whether wearing [itemId] in [slot] arms a hand, which empties the quiver of thrown ammo. */
  fun arms(itemId: Long, slot: EquipmentSlot): Boolean {
    val template = templates.templateOf(itemId) ?: return false

    return slot == EquipmentSlot.RIGHT_HAND ||
        (slot == EquipmentSlot.LEFT_HAND && template.weaponType?.isOffHand == false)
  }
}
