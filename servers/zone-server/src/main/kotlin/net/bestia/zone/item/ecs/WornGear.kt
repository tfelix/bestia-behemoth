package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.DirtyFlag
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.Equipment.EquippedItem
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.sync.Dirtyable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.util.EntityId

/**
 * The public face of [Equipment]: which item sits in which slot, so every client in range can draw it.
 * [WornGearSystem] keeps it in step with [Equipment], which stays owner-only.
 */
class WornGear : Component, Dirtyable {
  override val dirtyFlag = DirtyFlag()

  var itemIds: Map<EquipmentSlot, Long> = emptyMap()
    private set

  /** True while the item in [EquipmentSlot.LIGHT_SOURCE] burns. */
  var lightLit: Boolean = false
    private set

  /** How far the worn gear shines, in metres; 0 for not at all. */
  var glowMetres: Int = 0
    private set

  // What the values above were made from. Not sent to other nodes: a copy there makes its own once.
  @Transient
  private var shownWorn: Map<EquipmentSlot, EquippedItem>? = null
  @Transient
  private var shownInDark: Boolean = false
  @Transient
  private var shownGearGlow: Int = 0

  /**
   * Does nothing while [worn] is the same instance, see [Equipment.getWorn]. Marks the component dirty only when the
   * worn items or the light really changed: a torch that burns down is new gear, but looks the same.
   *
   * @param gearGlow how far gear like a lamp helm shines now, in metres
   */
  fun show(worn: Map<EquipmentSlot, EquippedItem>, dark: Boolean, gearGlow: Int) {
    if (worn === shownWorn && dark == shownInDark && gearGlow == shownGearGlow) {
      return
    }
    shownWorn = worn
    shownInDark = dark
    shownGearGlow = gearGlow

    val itemIds = worn.mapValues { (_, item) -> item.itemId }
    val lightLit = dark && EquipmentSlot.LIGHT_SOURCE in worn
    val glowMetres = maxOf(luminanceOf(worn), gearGlow)
    if (itemIds == this.itemIds && lightLit == this.lightLit && glowMetres == this.glowMetres) {
      return
    }
    this.itemIds = itemIds
    this.lightLit = lightLit
    this.glowMetres = glowMetres
    markDirty()
  }

  /** A Luminance enchantment glows 1 m a point; two accessories with it glow as far as the brighter. */
  private fun luminanceOf(worn: Map<EquipmentSlot, EquippedItem>): Int {
    return worn.values
      .flatMap { it.enchantments }
      .filter { it.enchantment == ItemEnchantmentId.LUMINANCE }
      .maxOfOrNull { it.strength } ?: 0
  }

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return WornGearComponentSMSG(
      entityId, itemIds.map { (slot, itemId) -> slot.ordinal to itemId.toInt() }, lightLit, glowMetres
    )
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets = SyncTargets.PublicInRange
}
