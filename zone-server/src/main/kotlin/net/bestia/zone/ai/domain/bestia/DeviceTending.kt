package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId

/**
 * How a bestia under TEND orders looks after its master's devices, such as Mana Harvesters: it empties what they
 * made into its bag and loads them from its job chest. The slice that owns the devices implements it.
 */
interface DeviceTending {

  val reads: ComponentClassSet
  val writes: ComponentClassSet

  /**
   * Its master's devices in [area] that want it now, nearest first: one with something to take out, or one that runs
   * low and can be loaded from its bag or from [chest], the job chest's contents, if it has one.
   */
  fun needingCareIn(world: World, bestiaId: EntityId, area: WorkArea, chest: Inventory?): List<OpenDevice>

  /**
   * Standing at [device]: takes out what it made, as far as the bag carries it, and loads it from the bag.
   *
   * @return whether anything moved
   */
  fun tend(world: World, bestiaId: EntityId, device: OpenDevice): Boolean

  companion object {
    /** For a world without devices, such as a test that is not about them. */
    val NONE = object : DeviceTending {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override fun needingCareIn(world: World, bestiaId: EntityId, area: WorkArea, chest: Inventory?) = emptyList<OpenDevice>()
      override fun tend(world: World, bestiaId: EntityId, device: OpenDevice) = false
    }
  }
}

/**
 * A device that wants a tender. [fetch] is what to take from the job chest first, item id to amount; empty when the bag
 * already holds enough, or nothing is to be loaded. [hasOutput] when something waits to be taken out.
 */
data class OpenDevice(
  val structureId: Long,
  val position: Vec3L,
  val fetch: Map<Long, Int>,
  val hasOutput: Boolean,
)
