package net.bestia.zone.world.stream

import net.bestia.bnet.proto.BiomeProto
import net.bestia.worldgen.bio.Biome

/** A worldgen [Biome] as the proto `Biome`. Exhaustive, so a new biome does not compile until the proto has it. */
object BiomeWire {

  fun toProto(biome: Biome): BiomeProto.Biome {
    return when (biome) {
      Biome.OCEAN -> BiomeProto.Biome.BIOME_OCEAN
      Biome.LAKE -> BiomeProto.Biome.BIOME_LAKE
      Biome.ICE_SHEET -> BiomeProto.Biome.BIOME_ICE_SHEET
      Biome.TUNDRA -> BiomeProto.Biome.BIOME_TUNDRA
      Biome.TAIGA -> BiomeProto.Biome.BIOME_TAIGA
      Biome.COLD_DESERT -> BiomeProto.Biome.BIOME_COLD_DESERT
      Biome.ALPINE -> BiomeProto.Biome.BIOME_ALPINE
      Biome.TEMPERATE_FOREST -> BiomeProto.Biome.BIOME_TEMPERATE_FOREST
      Biome.TEMPERATE_RAINFOREST -> BiomeProto.Biome.BIOME_TEMPERATE_RAINFOREST
      Biome.GRASSLAND -> BiomeProto.Biome.BIOME_GRASSLAND
      Biome.DRYLAND -> BiomeProto.Biome.BIOME_DRYLAND
      Biome.DESERT -> BiomeProto.Biome.BIOME_DESERT
      Biome.TROPICAL_SEASONAL_FOREST -> BiomeProto.Biome.BIOME_TROPICAL_SEASONAL_FOREST
      Biome.TROPICAL_RAINFOREST -> BiomeProto.Biome.BIOME_TROPICAL_RAINFOREST
      Biome.BOG -> BiomeProto.Biome.BIOME_BOG
      Biome.SWAMP -> BiomeProto.Biome.BIOME_SWAMP
      Biome.RIPARIAN -> BiomeProto.Biome.BIOME_RIPARIAN
      Biome.BEACH -> BiomeProto.Biome.BIOME_BEACH
      Biome.BADLANDS -> BiomeProto.Biome.BIOME_BADLANDS
      Biome.VOLCANIC_FIELD -> BiomeProto.Biome.BIOME_VOLCANIC_FIELD
      Biome.GEOTHERMAL_BASIN -> BiomeProto.Biome.BIOME_GEOTHERMAL_BASIN
    }
  }
}
