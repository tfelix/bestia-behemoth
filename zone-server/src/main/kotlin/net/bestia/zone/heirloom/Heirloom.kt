package net.bestia.zone.heirloom

import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity

/**
 * What one family lost: an ancestor who fell at [site], and what he carried, still lying with him.
 *
 * @param order which of the site's fallen he is, as the world generator numbered them
 * @param ancestorSeed what his name is drawn from
 * @param cause the battle or the fall of a town he died in, as a chronicle event id, or null when the chronicle
 *   names none
 * @param house the old ruling house the family claims to come down from, or null
 */
data class Heirloom(
  val site: Int,
  val order: Int,
  val at: Vec2d,
  val settlement: Int,
  val household: Int,
  val ancestorSeed: Long,
  val cause: Int?,
  val house: Int?,
) {

  /** The head of the family, who asks for it back. */
  val head: Long get() = TownsfolkIdentity.of(settlement, household, HEAD_MEMBER)

  val remains: WorldTarget get() = WorldTarget.remains(site, order)

  private companion object {
    /** `Household.head` is the first member. */
    const val HEAD_MEMBER = 0
  }
}
