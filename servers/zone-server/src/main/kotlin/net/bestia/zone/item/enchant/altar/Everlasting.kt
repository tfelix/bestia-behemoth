package net.bestia.zone.item.enchant.altar

import net.bestia.zone.item.enchant.ItemEnchantmentScript
import org.springframework.stereotype.Component

/**
 * Everlasting: the item wears slower. `EquipmentWear` reads it off the item itself, so nothing is added to the
 * wearer.
 */
@Component
class Everlasting : ItemEnchantmentScript
