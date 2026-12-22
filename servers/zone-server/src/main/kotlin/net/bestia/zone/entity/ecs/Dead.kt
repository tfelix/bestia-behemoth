package net.bestia.zone.entity.ecs

import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.sync.DirtyableComponent
import net.bestia.zone.sync.Removable
import net.bestia.zone.ecs.core.World
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId

/**
 * Entities with this tag are considered dead and their death logic will be executed.
 * This means:
 * - Loot is spawned
 * - EXP distributed
 *
 * For anything without an owner that is the whole story: [net.bestia.zone.spawn.ecs.DeathSystem] destroys it the same tick, and
 * the client hears about it as a `VanishEntitySMSG` of kind `DEATH`. A player-owned entity instead
 * keeps this component and stays lying where it fell until it respawns, which is why the tag carries
 * state and is synced: it is the body's visible condition, not a one-off event. [Removable], so
 * respawning - taking it off - re-sends the same message with `removed = true`.
 *
 * A class rather than the `data object` it used to be, because the dirty flag and [resolved] are
 * per-entity and a shared singleton instance would have every corpse writing over the same fields.
 */
class Dead : DirtyableComponent(), Removable {

  /**
   * Whether [net.bestia.zone.battle.ecs.damage.PlayerDeathSystem] has already charged this death's cost. The component outlives the
   * tick it was added on, so without this the EXP penalty would be applied again every tick the body
   * lies there.
   */
  var resolved: Boolean = false

  /**
   * Whether [net.bestia.zone.spawn.ecs.DeathSystem] has already spilled this death's blood.
   *
   * Separate from [resolved], which `PlayerDeathSystem` sets an order earlier - so by the time [net.bestia.zone.spawn.ecs.DeathSystem]
   * runs it is already true and cannot tell a first tick from a hundredth. Without a flag of its own a body
   * lying where it fell would soak the ground a little deeper every tick for as long as nobody respawned it.
   */
  var bled: Boolean = false

  /** Whether [net.bestia.zone.spawn.ecs.BestiaBagDropSystem] has already dropped this body's bag. */
  var bagDropped: Boolean = false

  /** An owned bestia overkilled by its killing blow, which [net.bestia.zone.master.bestia.PermanentBestiaDeathSystem] loses. */
  var lostForGood: Boolean = false

  /**
   * Killed by a critical hit or by far more than it had left, so the client tears the body apart. Only set for a body
   * that leaves the world with this death: one that stays lying has to be whole to respawn.
   */
  var violent: Boolean = false

  /** Whether [net.bestia.zone.master.ecs.DeathWearSystem] has already worn down the body's gear. */
  var gearWorn: Boolean = false

  /** Whether [net.bestia.zone.honor.PlayerKillHonorSystem] has already charged the killer. */
  var honorSettled: Boolean = false

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG {
    return DeadComponentSMSG(entityId = entityId, removed = removed)
  }

  // A corpse is as visible as the living entity was, so everyone nearby needs to see it.
  override fun syncTargets(world: World, entityId: EntityId): SyncTargets {
    return SyncTargets.PublicInRange
  }

  companion object {
    /**
     * `World.add` overwrites, and a player body keeps its [Dead] for as long as it lies there. Adding it again on a
     * second drain would reset the flags saying this death has already been paid for.
     *
     * @return true if [id] died just now
     */
    fun markOnce(world: World, id: EntityId, lostForGood: Boolean = false, violent: Boolean = false): Boolean {
      if (world.has(id, Dead::class)) {
        return false
      }

      val dead = Dead()
      dead.lostForGood = lostForGood
      dead.violent = violent
      world.add(id, dead)
      return true
    }
  }
}
