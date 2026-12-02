package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/**
 * How a bestia that took a commission on for its master finishes it: standing in the town the work is for, it walks
 * to the board there and clicks it, the way its master would. The slice that owns the boards implements it.
 */
interface CommissionHandover {

  val reads: ComponentClassSet

  /** The board where [bestiaId] has something to hand over now, in the town it stands in; null when it has nothing. */
  fun boardFor(world: World, bestiaId: EntityId): HandoverBoard?

  /** Standing at [board]: hands over, through the same interaction a client click goes through. */
  fun handOver(world: World, bestiaId: EntityId, board: HandoverBoard)

  companion object {
    /** For a world without boards, such as a test that is not about them. */
    val NONE = object : CommissionHandover {
      override val reads: ComponentClassSet = emptySet()
      override fun boardFor(world: World, bestiaId: EntityId): HandoverBoard? = null
      override fun handOver(world: World, bestiaId: EntityId, board: HandoverBoard) = Unit
    }
  }
}

data class HandoverBoard(val boardEntityId: EntityId, val position: Vec3L)
