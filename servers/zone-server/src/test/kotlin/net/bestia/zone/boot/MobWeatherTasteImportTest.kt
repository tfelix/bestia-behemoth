package net.bestia.zone.boot

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import net.bestia.worldgen.climate.WeatherKind
import net.bestia.zone.weather.WeatherTaste
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MobWeatherTasteImportTest {

  private val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule()

  private fun read(weather: String): MobImporterBootRunner.MobYmlDto {
    val yaml = """
      id: 1
      identifier: salamander
      name: Salamander
      kind: ELEMENTAL
      gore: FLESH
      level-min: 1
      level-max: 3
      move-speed: 4.0
      health: 10
      mana: 5
      experience: 4
      loot: []
      $weather
    """.trimIndent()

    return mapper.readValue(yaml, MobImporterBootRunner.MobYmlDto::class.java)
  }

  @Test
  fun `weather likes and dislikes are read as authored`() {
    val salamander = read("weather: { likes: [CLEAR], dislikes: [RAIN, SNOW] }")

    assertEquals(WeatherTaste(setOf(WeatherKind.CLEAR), setOf(WeatherKind.RAIN, WeatherKind.SNOW)), salamander.weather)
  }

  @Test
  fun `a species without the key does not care about the weather`() {
    assertNull(read("").weather)
  }

  @Test
  fun `a weather both liked and disliked is refused`() {
    assertThrows<IllegalArgumentException> { WeatherTaste(likes = setOf(WeatherKind.RAIN), dislikes = setOf(WeatherKind.RAIN)) }
  }
}
