package net.bestia.zone.prop.kit

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PlayerStructureService
import org.springframework.stereotype.Component

/** The Doorway Kit: a wall with a gap to walk through. */
@Component
class DoorwayKitScript(
  structures: PlayerStructureService
) : StructureKitScript(structures, StaticEntityKind.STRUCTURE_DOORWAY, BUILD_SECONDS, BUILDING_REACH) {

  override val itemId = 821L
}
