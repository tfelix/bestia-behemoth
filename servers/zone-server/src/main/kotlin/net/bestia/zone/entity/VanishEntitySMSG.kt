package net.bestia.zone.entity

import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.protocol.VanishEntitySmsgProto
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId

data class VanishEntitySMSG(
  override val entityId: EntityId,
  val kind: VanishKind,
  /** Whether the body was torn apart, see [net.bestia.zone.entity.ecs.Dead.violent]. Only for a [VanishKind.DEATH]. */
  val violent: Boolean = false,
) : EntitySMSG {

  enum class VanishKind {
    /** Removed from the world for a reason the client is not told. */
    GONE,

    /** Killed, so a death animation is worth playing. */
    DEATH,

    /**
     * Still alive, just no longer in view - the chunk it stands in has left this client's subscription.
     *
     * Distinct from [GONE] because it must not play a send-off: an entity pacing a chunk boundary would
     * otherwise fade out and back repeatedly, and the client has to be free to drop the node at once.
     */
    OUT_OF_SIGHT
  }

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val kind = when (kind) {
      VanishKind.GONE -> VanishEntitySmsgProto.VanishKind.GONE
      VanishKind.DEATH -> VanishEntitySmsgProto.VanishKind.DEATH
      VanishKind.OUT_OF_SIGHT -> VanishEntitySmsgProto.VanishKind.OUT_OF_SIGHT
    }

    update.setVanish(VanishEntitySmsgProto.VanishEntitySMSG.newBuilder().setKind(kind).setViolent(violent))
  }
}