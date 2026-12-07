package net.bestia.zone.questgen.heir

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.prop.WorldObjectSource
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * A chest by every founder's tomb of a house without heir. It stands before anybody claims the house, so the tomb
 * itself hints that something waits there for the heir.
 */
@Component
class HeirChests(
  private val tombs: HouseTombs,
  private val worldService: WorldService,
  private val propKinds: PropKindRegistry,
) : WorldObjectSource {

  override val kinds = setOf(StaticEntityKind.HEIR_CHEST)

  override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> {
    val chunkSize = worldService.config.chunkSize.toLong()

    return tombs.all()
      .filter { Math.floorDiv(it.chest.x, chunkSize).toInt() == chunk.x && Math.floorDiv(it.chest.y, chunkSize).toInt() == chunk.y }
      .map { tomb ->
        WorldObjectSite(
          kind = StaticEntityKind.HEIR_CHEST,
          propId = 0,
          position = tomb.chest,
          variant = 0,
          heightDm = (propKinds.of(StaticEntityKind.HEIR_CHEST).collider.height * 10).toInt(),
          yaw = tomb.chestYaw,
        )
      }
  }
}
