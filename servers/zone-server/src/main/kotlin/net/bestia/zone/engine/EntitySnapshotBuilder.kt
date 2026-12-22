package net.bestia.zone.engine

import net.bestia.zone.aoi.EntityAudience
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.master.ecs.MasterVisual
import net.bestia.zone.sync.Dirtyable
import net.bestia.zone.ecs.core.World
import net.bestia.zone.sync.dirtyableComponentTypes
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.townsfolk.ecs.TownsfolkVisual
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.message.EntityUpdate
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

/**
 * Everything one account has to be told for an entity it has just been able to see, as the ordinary
 * per-component messages.
 *
 * Built from [dirtyableComponentTypes] rather than a hand-written list of builders, so a new syncable
 * component is in a snapshot the moment it exists.
 */
@Component
class EntitySnapshotBuilder(
  private val audience: EntityAudience,
) {

  /**
   * Component types whose message has to arrive before the others, in this order; the rest follow in whatever
   * order the scan produced.
   *
   * `entity.gd` needs two of these ordered: a visual first, because anything routed through
   * `_get_visual_for_method` is dropped with an error while the node has no visual child; and [Position]
   * before [Path], because `update_path` anchors its waypoint chain on where the entity currently is, which
   * on a node created this frame is the world origin.
   */
  private val sendFirst: List<KClass<*>> = listOf(
    EntityVisual::class,
    MasterVisual::class,
    TownsfolkVisual::class,
    Position::class,
    Speed::class,
    Path::class
  )

  private val orderedTypes = dirtyableComponentTypes.sortedBy { type ->
    sendFirst.indexOf(type).let { if (it < 0) sendFirst.size else it }
  }

  /**
   * @param accountId who is being told. Decides which components are included: this is the whole of the
   *   filtering, so a snapshot cannot leak another player's inventory.
   */
  fun build(world: World, entityId: EntityId, accountId: AccountId): List<EntitySMSG> {
    return snapshotOf(world, entityId).updateFor(accountId).messages
  }

  /**
   * Every message an entity's snapshot can contain, with who may see each. Built once and filtered per
   * viewer, because a crowd arriving in one chunk is seen by everyone who holds it.
   *
   * [SyncTargets.OwnerOnly] is left out even for the owner's own entity. The observer holds their own chunk
   * from login onwards and re-holds it after every teleport, so an owner-only component here would be
   * re-delivered on each of those - and a re-delivered `LogoutIntent` restarts the client's logout
   * countdown. `GetSelfHandler.resyncOwnerComponents` owns that channel.
   */
  fun snapshotOf(world: World, entityId: EntityId): Snapshot {
    val ownerAndParty by lazy(LazyThreadSafetyMode.NONE) {
      SyncTargets.Accounts(audience.ownerAndParty(world, entityId))
    }
    val ownerAndGuild by lazy(LazyThreadSafetyMode.NONE) {
      SyncTargets.Accounts(audience.ownerAndGuild(world, entityId))
    }

    val entries = orderedTypes.mapNotNull { type ->
      val component = world.get(entityId, type) as? Dirtyable ?: return@mapNotNull null

      val targets = when (val declared = component.syncTargets(world, entityId)) {
        is SyncTargets.OwnerOnly -> return@mapNotNull null
        is SyncTargets.OwnerAndParty -> ownerAndParty
        is SyncTargets.OwnerAndGuild -> ownerAndGuild
        else -> declared
      }

      targets to component.toEntityMessage(entityId)
    }
    return Snapshot(entityId, entries)
  }

  class Snapshot internal constructor(
    private val entityId: EntityId,
    private val entries: List<Pair<SyncTargets, EntitySMSG>>,
  ) {

    /** One instance for everybody who sees the public components only, so it is serialised once for all of them. */
    private val publicUpdate by lazy(LazyThreadSafetyMode.NONE) {
      EntityUpdate(entityId, entries.filter { (targets, _) -> targets is SyncTargets.PublicInRange }.map { it.second })
    }

    /** Without messages when [accountId] may see nothing of the entity. */
    fun updateFor(accountId: AccountId): EntityUpdate {
      if (entries.none { (targets, _) -> isNamedIn(targets, accountId) }) return publicUpdate

      val visible = entries.filter { (targets, _) ->
        targets is SyncTargets.PublicInRange || isNamedIn(targets, accountId)
      }
      return EntityUpdate(entityId, visible.map { it.second })
    }

    private fun isNamedIn(targets: SyncTargets, accountId: AccountId): Boolean {
      return when (targets) {
        is SyncTargets.Accounts -> accountId in targets.accountIds
        is SyncTargets.PublicInRange -> false
        // Resolved to Accounts in snapshotOf, or left out.
        is SyncTargets.OwnerOnly, is SyncTargets.OwnerAndParty, is SyncTargets.OwnerAndGuild -> false
      }
    }
  }
}
