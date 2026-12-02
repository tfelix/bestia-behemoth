package net.bestia.zone.party.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.sync.DirtyableComponent
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/**
 * Where a master or player bestia stands, for the map of the other members of its master's party. On every such
 * entity; [PartyMemberBeaconSystem] keeps it current and decides who hears it.
 *
 * Coarser than [net.bestia.zone.movement.ecs.Position] for the reason [net.bestia.zone.guild.ecs.GuildMemberBeacon]
 * is: the party hears it at any distance.
 */
class PartyMemberBeacon : DirtyableComponent() {

  var position: Vec3L = Vec3L.ZERO
    private set
  var masterId: Long = 0
    private set

  /** The party members being played, the owner left out: it sees its own entities anyway. */
  var audience: Set<AccountId> = emptySet()
    private set
  private var placed = false

  fun update(position: Vec3L, masterId: Long, audience: Set<AccountId>) {
    val hasNewListeners = !this.audience.containsAll(audience)
    this.audience = audience

    if (hasMovedFarFrom(position) || masterId != this.masterId || hasNewListeners) {
      this.position = position
      this.masterId = masterId
      placed = true
      markDirty()
    }
  }

  private fun hasMovedFarFrom(next: Vec3L): Boolean {
    val dx = next.x - position.x
    val dy = next.y - position.y

    return !placed || dx * dx + dy * dy >= MOVE_THRESHOLD_METRES * MOVE_THRESHOLD_METRES
  }

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return PartyMemberBeaconComponentSMSG(entityId = entityId, position = position, masterId = masterId)
  }

  override fun syncTargets(world: World, entityId: EntityId): SyncTargets {
    return SyncTargets.Accounts(audience)
  }

  companion object {
    const val MOVE_THRESHOLD_METRES = 4L
  }
}
