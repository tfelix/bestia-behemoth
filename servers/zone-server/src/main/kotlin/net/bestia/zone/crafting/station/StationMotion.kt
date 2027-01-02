package net.bestia.zone.crafting.station

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.entity.StaticEntityKind

/** What a crafter can be seen doing at each station. */
object StationMotion {

  /** [station] is null for what is made by hand, without any station. */
  fun of(station: StaticEntityKind?): CastWork {
    return when (station) {
      StaticEntityKind.FORGE, StaticEntityKind.MINT -> CastWork.CAST_WORK_SMITHING
      StaticEntityKind.FURNACE, StaticEntityKind.GLASS_FURNACE, StaticEntityKind.GLASSBLOWING_BENCH -> CastWork.CAST_WORK_FIRING
      StaticEntityKind.WORKBENCH -> CastWork.CAST_WORK_SAWING
      StaticEntityKind.CAMPFIRE -> CastWork.CAST_WORK_COOKING
      StaticEntityKind.ALCHEMY_LABORATORY, StaticEntityKind.TRANSMUTATION_WORKBENCH -> CastWork.CAST_WORK_BREWING
      StaticEntityKind.GEM_CUT_STATION, StaticEntityKind.CARVING_TABLE -> CastWork.CAST_WORK_CUTTING
      StaticEntityKind.ENCHANTMENT_ALTAR -> CastWork.CAST_WORK_ENCHANTING
      else -> CastWork.CAST_WORK_HANDIWORK
    }
  }
}
