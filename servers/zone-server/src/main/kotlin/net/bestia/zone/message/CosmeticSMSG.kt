package net.bestia.zone.message

import net.bestia.zone.util.EntityId

/**
 * An event that only draws an effect over an entity, such as a damage number. A client that misses it knows the
 * same about the world, so it goes only to who stands near enough to see the effect, and to who has part in it.
 */
interface CosmeticSMSG : SMSG {

  /** Who caused it. Its player is told from any distance, as the player of the entity it happened to is. */
  val sourceEntityId: EntityId
}
