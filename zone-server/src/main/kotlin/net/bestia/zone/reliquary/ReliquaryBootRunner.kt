package net.bestia.zone.reliquary

import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.reliquary.ecs.Reliquary
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Raises a treasury box at the door of every temple, and lays the artifacts the history kept into them. The boxes
 * are not stored as entities, so every boot raises them again; what they hold is stored. After the Envoys (114),
 * who stand at the same door.
 */
@Component
@Order(116)
class ReliquaryBootRunner(
  private val sites: SettlementSiteIndex,
  private val reliquaries: Reliquaries,
  private val world: World,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    val temples = sites.sitesOf(SettlementTier.entries.toSet())
      .mapNotNull { site -> site.buildingsOf(BuildingFunction.TEMPLE).firstOrNull()?.let { site.index to sites.doorstepOf(it) } }
      .toMap()

    val boxes = temples.mapValues { (_, door) -> Vec3L(door.x - BESIDE_THE_ENVOYS, door.y, door.z) }.filterValues { ownedCells.owns(it) }
    boxes.forEach { (town, at) -> raise(town, at) }
    // By every town of the world, not only this node's: what a town's box holds is saved under the town.
    reliquaries.keepWhatTheHistoryKept(temples.keys)

    LOG.info { "Raised ${boxes.size} temple treasury boxes" }
  }

  private fun raise(town: Int, at: Vec3L) {
    world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.RELIQUARY.ordinal.toLong()))
      add(id, Reliquary(town))
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** Envoys stand up to two units either side of the door; the box stands clear of them. */
    const val BESIDE_THE_ENVOYS = 4L
  }
}
