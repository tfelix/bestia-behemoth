package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** How a builder finds and repairs its master's buildings. The crafting slice owns repairs. */
interface StructureRepairs {

  val reads: ComponentClassSet
  val writes: ComponentClassSet

  /** Its master's buildings in [area] it may repair, nearest first. */
  fun damagedIn(world: World, bestiaId: EntityId, area: WorkArea): List<OpenRepair>

  /** Starts repairing, paying the materials from its bag. @return false when it cannot, for want of materials say */
  fun start(world: World, bestiaId: EntityId, repair: OpenRepair): Boolean

  fun isRepairing(world: World, bestiaId: EntityId, repair: OpenRepair): Boolean

  companion object {
    /** For a world without repairs, such as a test that is not about them. */
    val NONE = object : StructureRepairs {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override fun damagedIn(world: World, bestiaId: EntityId, area: WorkArea) = emptyList<OpenRepair>()
      override fun start(world: World, bestiaId: EntityId, repair: OpenRepair) = false
      override fun isRepairing(world: World, bestiaId: EntityId, repair: OpenRepair) = false
    }
  }
}
