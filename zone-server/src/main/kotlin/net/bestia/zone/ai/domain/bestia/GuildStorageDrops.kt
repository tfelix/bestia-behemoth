package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId

/** How a carrier puts goods into its master's guild storage, never taking any out. The stronghold slice owns it. */
interface GuildStorageDrops {

  val reads: ComponentClassSet
  val writes: ComponentClassSet

  /** Whether the master's guild takes goods from this carrier. */
  enum class Standing {
    ALLOWED,

    /** Not known yet: the master is offline and the guild is still being looked up. */
    UNKNOWN,

    /** No guild, a rank that may not deposit, no guild storage, or no steward to hand it to. */
    REFUSED,
  }

  /** One of the guild's stewards, where its storage takes goods. */
  data class Steward(val entityId: EntityId, val position: Vec3L)

  fun standingOf(world: World, bestiaId: EntityId): Standing

  /** The guild's steward nearest [near]; null without one. */
  fun stewardNear(world: World, bestiaId: EntityId, near: Vec3L): Steward?

  /** Which of [goods] the guild storage still takes. */
  fun whatFits(world: World, bestiaId: EntityId, goods: List<Inventory.Item>): List<Inventory.Item>

  /** Hands in what fits, standing at [steward]. @return item id to amount handed in */
  fun handIn(world: World, bestiaId: EntityId, steward: Steward, goods: List<Inventory.Item>): Map<Long, Int>

  companion object {
    /** For a world without strongholds, such as a test that is not about them. */
    val NONE = object : GuildStorageDrops {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override fun standingOf(world: World, bestiaId: EntityId) = Standing.REFUSED
      override fun stewardNear(world: World, bestiaId: EntityId, near: Vec3L): Steward? = null
      override fun whatFits(world: World, bestiaId: EntityId, goods: List<Inventory.Item>) = emptyList<Inventory.Item>()
      override fun handIn(world: World, bestiaId: EntityId, steward: Steward, goods: List<Inventory.Item>) = emptyMap<Long, Int>()
    }
  }
}
