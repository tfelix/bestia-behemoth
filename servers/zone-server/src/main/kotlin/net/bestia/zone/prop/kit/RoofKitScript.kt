package net.bestia.zone.prop.kit

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PlayerStructureService
import org.springframework.stereotype.Component

/** The Roof Kit: a thin cover two metres square, laid over walls. */
@Component
class RoofKitScript(
  structures: PlayerStructureService
) : StructureKitScript(structures, StaticEntityKind.STRUCTURE_ROOF, BUILD_SECONDS, BUILDING_REACH) {

  override val itemId = 822L
}
