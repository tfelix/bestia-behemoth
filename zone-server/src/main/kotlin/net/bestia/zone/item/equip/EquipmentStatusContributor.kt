package net.bestia.zone.item.equip

import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.battle.status.StatusValueContributor
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ammo.QuiverAmmoSupply
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.enchant.ItemEnchantmentScripts
import net.bestia.zone.item.essence.EssenceStats
import net.bestia.zone.item.equip.script.EquipmentScriptRegistry
import net.bestia.zone.util.EntityId
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class EquipmentStatusContributor(
  private val equipmentScriptRegistry: EquipmentScriptRegistry,
  private val itemStatCatalog: ItemStatCatalog,
  private val templates: ItemTemplateRegistry,
  private val essences: EssenceStats,
  private val enchantmentScripts: ItemEnchantmentScripts,
  private val clock: Clock = Clock.systemUTC(),
) : StatusValueContributor {

  override val reads: ComponentClassSet = setOf(Equipment::class, Inventory::class)

  override fun contribute(context: StatusValueRecalcContext, world: World, id: EntityId) {
    val worn = world.get(id, Equipment::class)?.getWorn().orEmpty()
    for ((slot, item) in worn) {
      val stats = ItemStats(itemStatCatalog.sheetOf(item.itemId), item.rolledStats)
      val wear = { equipmentScriptRegistry.getByItemId(item.itemId).apply(context, slot, item.upgradeLevel, stats) }
      if (slot == EquipmentSlot.LEFT_HAND && isWeapon(item.itemId)) context.bookAttackToOffHand(wear) else wear()
    }

    // The damage formula prices refinement for the right hand only, and only the right hand can shoot.
    val rightHand = worn[EquipmentSlot.RIGHT_HAND]
    context.weaponUpgradeLevel = rightHand?.upgradeLevel ?: 0
    context.rangedWeapon = rightHand?.let { templates.templateOf(it.itemId)?.rangedWeapon }

    context.heldWeaponType = rightHand?.let { templates.templateOf(it.itemId)?.weaponType }
    if (rightHand == null) {
      throwFromQuiver(world, id, context)
    }
    context.heldTool = rightHand?.let { templates.templateOf(it.itemId)?.toolKind }
    context.offHandWeaponType = worn[EquipmentSlot.LEFT_HAND]?.let { templates.templateOf(it.itemId)?.weaponType }
    context.offHandUpgradeLevel = worn[EquipmentSlot.LEFT_HAND]?.upgradeLevel ?: 0
    context.bodyArmorType = worn[EquipmentSlot.ARMOR]?.let { templates.templateOf(it.itemId)?.armorType }
    context.shieldArmorType = worn[EquipmentSlot.LEFT_HAND]?.let { templates.templateOf(it.itemId)?.armorType }
    context.wornArmorTypes = worn.values.mapNotNull { templates.templateOf(it.itemId)?.armorType }

    context.potencyFocus += focusOf(context.heldWeaponType) + focusOf(context.offHandWeaponType)
    applyWornEnchantments(worn, context)
    applyEnchantmentsOf(rightHand, context)

    essences.applyTo(context, worn.values)
  }

  /**
   * An empty right hand throws the quiver's thrown ammo, as far as the first piece the bag still holds reaches. With
   * none left it takes the first thrown entry's reach, so a refilled bag throws again without a recalc.
   */
  private fun throwFromQuiver(world: World, id: EntityId, context: StatusValueRecalcContext) {
    val quiver = world.get(id, Equipment::class)?.getQuiver().orEmpty()
    val inventory = world.get(id, Inventory::class)
    val thrown = quiver.mapNotNull { itemId -> templates.templateOf(itemId)?.takeIf { it.thrownWeapon != null } }
    val next = thrown.firstOrNull { inventory != null && QuiverAmmoSupply.shotsLeft(inventory, it) > 0 }
      ?: thrown.firstOrNull()
      ?: return

    context.rangedWeapon = next.thrownWeapon
    context.heldWeaponType = WeaponType.THROWN
  }

  /**
   * Every slot: an Altar enchantment works wherever the item it fits is worn. Before the weapon hand's, so a passing
   * endow overrides a brand's element for as long as it lasts.
   */
  private fun applyWornEnchantments(
    worn: Map<EquipmentSlot, Equipment.EquippedItem>,
    context: StatusValueRecalcContext,
  ) {
    val now = clock.instant()
    for ((slot, item) in worn) {
      item.enchantments
        .filterNot { it.hasEnded(now) }
        .forEach { enchantmentScripts.of(it.enchantment).onWornRecalc(context, it, slot) }
    }
  }

  /** Only the weapon hand: an endow is on the blade that strikes, not on a shield or a second blade. */
  private fun applyEnchantmentsOf(weapon: Equipment.EquippedItem?, context: StatusValueRecalcContext) {
    val now = clock.instant()
    weapon?.enchantments
      ?.filterNot { it.hasEnded(now) }
      ?.forEach { enchantmentScripts.of(it.enchantment).onWielderRecalc(context, it) }
  }

  /** A second weapon, rather than a shield or a tome. */
  private fun isWeapon(itemId: Long): Boolean {
    return templates.templateOf(itemId)?.weaponType?.isDualWieldable == true
  }

  /** A caster's tools steady the spell: Potency's Focus term, by what is held. */
  private fun focusOf(weaponType: WeaponType?): Int {
    return when (weaponType) {
      WeaponType.STAFF -> STAFF_FOCUS
      WeaponType.TOME -> TOME_FOCUS
      WeaponType.WAND -> WAND_FOCUS
      else -> 0
    }
  }

  private companion object {
    const val STAFF_FOCUS = 6
    const val TOME_FOCUS = 4
    const val WAND_FOCUS = 3
  }
}
