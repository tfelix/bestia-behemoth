package net.bestia.zone.world

import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorldSeedBindingTest {

  /** How the deployment takes back the public seed of `application.yml`. */
  @Test
  fun `an empty seed is no seed, so a new world draws a random one`() {
    assertNull(bind("").seed)
    assertEquals(42L, bind("42").seed)
  }

  private fun bind(seed: String): WorldGenConfig {
    val source = MapConfigurationPropertySource(mapOf("worldgen.name" to "Genesis", "worldgen.seed" to seed))
    return Binder(source).bind("worldgen", WorldGenConfig::class.java).get()
  }
}
