package net.bestia.zone.spawn.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.util.EntityId

/**
 * Den creatures that no den of this node counts. A creature that walked over a border leaves its den's count,
 * and the den's node cannot take it out of the world any more. So the node it stands on does: a stray goes
 * when no player is near for a while. One that comes home takes a free place in its den again.
 */
class DenStrays(
  private val deletionQueue: PersistedEntityDeletionQueue,
  private val metrics: GameMetrics,
) {

  private val aloneSince = HashMap<EntityId, Float>()

  fun sweep(world: World, players: List<Vec3L>, elapsed: Float) {
    val dens = HashMap<DenIdentity, Spawner>()
    world.each(Spawner::class) { _, den -> dens[den.identity] = den }

    val strays = HashMap<EntityId, Vec3L?>()
    world.each(DenMember::class) { id, member ->
      if (world.has(id, NotRestocked::class)) return@each
      val den = dens[member.den]
      when {
        den == null -> strays[id] = positionOf(world, id)
        id in den.spawnedEntities -> Unit
        den.spawnedEntities.size < den.maxSpawnCount -> den.spawnedEntities.add(id)
        else -> strays[id] = positionOf(world, id)
      }
    }

    aloneSince.keys.retainAll(strays.keys)
    for ((id, position) in strays) {
      if (position != null && players.any { isNear(it, position) }) {
        aloneSince.remove(id)
        continue
      }

      val since = aloneSince.getOrPut(id) { elapsed }
      if (elapsed - since >= SpawnerSystem.UNLOAD_DELAY_SECONDS) takeOut(world, id)
    }
  }

  private fun positionOf(world: World, id: EntityId): Vec3L? {
    return world.get(id, Position::class)?.toVec3L()
  }

  private fun isNear(player: Vec3L, position: Vec3L): Boolean {
    val dx = player.x - position.x
    val dy = player.y - position.y

    return dx * dx + dy * dy <= KEPT_NEAR_PLAYER * KEPT_NEAR_PLAYER
  }

  private fun takeOut(world: World, id: EntityId) {
    aloneSince.remove(id)
    deletionQueue.enqueue(id)
    world.destroy(id)
    metrics.despawned(GameMetrics.Despawn.DEN_STRAY)
  }

  private companion object {
    /** As far as a den wakes for a player by default: a stray lives where its pack would. */
    const val KEPT_NEAR_PLAYER = 220L
  }
}
