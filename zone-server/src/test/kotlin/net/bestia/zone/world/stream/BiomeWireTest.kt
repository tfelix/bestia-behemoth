package net.bestia.zone.world.stream

import net.bestia.worldgen.bio.Biome
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class BiomeWireTest {

  /** The client reads the biome back by its proto name, so a mapping to the wrong value would mislabel the land. */
  @Test
  fun `every biome goes on the wire under its own name`() {
    for (biome in Biome.entries) {
      assertEquals("BIOME_${biome.name}", BiomeWire.toProto(biome).name)
    }
  }
}
