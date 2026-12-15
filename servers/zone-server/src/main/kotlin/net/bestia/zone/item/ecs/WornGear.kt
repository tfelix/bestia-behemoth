package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.DirtyFlag
import net.bestia.zone.ecs.core.World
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

  /** A Luminance enchantment's light in metres; 0 for none. */
  var glowMetres: Int = 0
    private set

  /** Marks the component dirty only when the worn items or the light really changed. */
  fun show(worn: Map<EquipmentSlot, Long>, lightLit: Boolean = false, glowMetres: Int = 0) {
    if (worn == itemIds && lightLit == this.lightLit && glowMetres == this.glowMetres) {
      return
    }
    itemIds = worn
    this.lightLit = lightLit
    this.glowMetres = glowMetres
    markDirty()
  }

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return WornGearComponentSMSG(
      entityId, itemIds.map { (slot, itemId) -> slot.ordinal to itemId.toInt() }, lightLit, glowMetres
    )
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets = SyncTargets.PublicInRange
}
