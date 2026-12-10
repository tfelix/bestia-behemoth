package net.bestia.zone.reliquary

import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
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
  private val boxes: ReliquaryBoxes,
  private val reliquaries: Reliquaries,
  private val world: World,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    boxes.read(ownedCells.current()).into(world)
    // By every town of the world, not only this node's: what a town's box holds is saved under the town.
    reliquaries.keepWhatTheHistoryKept(boxes.towns())
  }
}
