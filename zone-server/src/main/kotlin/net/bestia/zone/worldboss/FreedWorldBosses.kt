package net.bestia.zone.worldboss

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * The world bosses that walk free since their seal broke. Such a boss has no den, so whatever keys a boss by its
 * lair - a bounty, slain tracking - keys it by [boardIdOf] instead. Tick thread.
 */
@Service
class FreedWorldBosses(private val monsters: WorldBossMonsters) {

  /** A freed boss standing in the world now. */
  data class Standing(val boardId: Long, val speciesId: Long, val at: Vec3L)

  /**
   * The id a freed boss of [speciesId] goes by in place of a lair's feature id, or null for a species that is no
   * world boss. Negative, so it never names a real feature.
   */
  fun boardIdOf(speciesId: Long): Long? = monsters.monsterOf(speciesId)?.let { -(it + 1L) }

  /** Whether [id] is a world boss that nobody owns and no den holds: one a broken seal let out. */
  fun isFreed(world: World, id: EntityId): Boolean {
    val visual = world.get(id, EntityVisual::class)?.takeIf { it.kind == VisualKind.BESTIA } ?: return false
    if (world.has(id, Account::class) || world.has(id, DenMember::class)) return false

    return monsters.monsterOf(visual.id) != null
  }

  fun standing(world: World): List<Standing> {
    return world.query(EntityVisual::class, Position::class).map { id ->
      if (!isFreed(world, id)) return@map null
      val species = get<EntityVisual>().id
      Standing(boardIdOf(species) ?: return@map null, species, get<Position>().toVec3L())
    }.filterNotNull()
  }

  companion object {
    /** What [isFreed] reads, for a system's own `reads`. */
    val READS: ComponentClassSet = setOf(EntityVisual::class, Account::class, DenMember::class)
  }
}
