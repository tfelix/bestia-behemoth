package net.bestia.zone.prop

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Puts a construction site into the world.
 *
 * Deliberately **not** [WorldObjectResidencyService.spawn], which every other structure goes through: that one
 * builds a static prop, and a site has to be an ordinary entity to be able to report its progress at all - see
 * [ConstructionSite]. Everything the two have in common is the row behind them.
 *
 * Components are attached inside the `createEntity` lambda for the reason `BestiaEntitySpawner` documents:
 * `World.add` defers to the end of the tick when called from inside a system, and a site placed mid-tick would
 * otherwise be briefly componentless.
 */
@Component
class ConstructionSiteSpawner {

  fun spawn(world: World, entry: StructureEntry): EntityId {
    require(entry.isUnderConstruction) { "Structure ${entry.id} is finished and has no site to spawn" }

    val configure: World.(EntityId) -> Unit = { id ->
      // Stays `Ungrounded`: the position came off a client's raycast, so its z is a guess like every other
      // client-supplied one, and `ChunkStreamSystem.groundNewcomers` is what settles it.
      add(id, Position.fromVec3(entry.position))
      add(id, EntityVisual(VisualKind.STRUCTURE, entry.kind.ordinal.toLong()))
      add(id, Health(current = ConstructionSite.START_HP, max = ConstructionSite.START_HP))
      // The same baseline, for the same reason, that `PropPromotionService` gives a tree it makes attackable.
      add(id, CombatStats(CombatValues.OBJECT_BASELINE))
      add(id, PlayerStructureIdentity(entry.id, entry.ownerAccountId, entry.ownerMasterId))
      add(
        id,
        ConstructionSite(
          kind = entry.kind,
          ownerMasterId = entry.ownerMasterId,
          structureId = entry.id,
          yaw = entry.yaw,
          totalSeconds = entry.totalBuildSeconds,
          remainingSeconds = entry.remainingBuildSeconds
        )
      )
    }

    val entityId = world.createEntity(configure)

    LOG.debug { "Construction site for structure ${entry.id} (${entry.kind}) is entity $entityId" }

    return entityId
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
