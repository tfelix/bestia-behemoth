package net.bestia.zone.weather

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.climate.LocalTemperature
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.boot.MobImporterBootRunner.MobYmlDto
import net.bestia.zone.spawn.ecs.WildSpawnConfig
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.GeneratedWorlds
import net.bestia.zone.world.ReadsLargeWorlds
import org.junit.jupiter.api.Disabled
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.test.Test

/**
 * The air each species meets at home over a year: the numbers behind every `comfort-min/max` in `mob/`.
 * A report, not a check - enable it when a species, its habitat or the climate changes.
 *
 * Sampled like `LocalTemperatureTest` sampled the master window: eight hours at eight points of the year, without
 * the weather. Home is the dens the spawner gives a species; a species with fewer than [MIN_DENS] of them is
 * measured on the land of its habitat instead. The window leaves [OUTSIDE_SHARE] of the samples outside.
 *
 * Desert and fire species bear the heat and suffer the cold, more at night than by day. Their suggested window starts
 * at a daytime low and reaches at least their spawn maximum. The diurnal swing is small on these worlds, so a
 * cold edge that only nights fall below does not exist.
 */
@Disabled("Tuning report, not a check. See the class note.")
@ReadsLargeWorlds
class SpeciesComfortCalibrationTest {

  private class Home(val source: String) {
    val air = ArrayList<Double>()
    val dayAir = ArrayList<Double>()
    var places = 0
  }

  @Test
  fun `the air at each species' home`() {
    val species = readSpecies()
    val dens = HashMap<Long, Home>()
    val habitats = HashMap<Long, Home>()
    val worlds = listOf(GeneratedWorlds.dev()) + GeneratedWorlds.SEEDS.map { GeneratedWorlds.of(it) }

    for (generated in worlds) {
      val temperature = temperatureOf(generated)
      val stocking = WildSpawnerService.stock(
        generated, generated.config.seed, worldId = 1, species.map { WildSpawnerService.Candidate(it) }, WildSpawnConfig()
      )

      for (den in stocking.dens) {
        val x = den.position.x * generated.config.voxelSize
        val y = den.position.y * generated.config.voxelSize
        val home = dens.getOrPut(den.bestiaId) { Home("dens") }
        home.places++
        sampleYear(temperature, x, y, generated.base.heightAt(x, y), home)
      }
    }

    val thin = species.filter { (dens[it.id]?.places ?: 0) < MIN_DENS && !it.boss && !it.worldBoss && it.habitat.isNotEmpty() }
    for (generated in worlds) {
      sampleHabitats(generated, thin, habitats)
    }

    println("| species | element | source | places | spawn | measured | suggested |")
    println("| --- | --- | --- | ---: | --- | --- | --- |")
    for (bestia in species.sortedBy { it.identifier }) {
      val home = habitats[bestia.id]?.takeIf { it.places > 0 } ?: dens[bestia.id]?.takeIf { it.places >= MIN_DENS } ?: continue
      val air = home.air.sorted()
      val low = floor(quantile(air, OUTSIDE_SHARE / 2))
      val high = ceil(quantile(air, 1 - OUTSIDE_SHARE / 2))
      val suggested = if (bestia.lovesHeat()) {
        floor(quantile(home.dayAir.sorted(), HEAT_LOVER_COLD_DAYS)) to maxOf(bestia.temperatureMaxCelsius ?: high, high)
      } else {
        low to high
      }

      println(
        "| ${bestia.identifier} | ${bestia.element} | ${home.source} | ${home.places} " +
          "| ${bestia.temperatureMinCelsius}..${bestia.temperatureMaxCelsius} | ${low.toInt()}..${high.toInt()} " +
          "| ${suggested.first.toInt()}..${suggested.second.toInt()} |"
      )
    }

    val unmeasured = species.filter { (habitats[it.id]?.places ?: 0) == 0 && (dens[it.id]?.places ?: 0) < MIN_DENS }
    println("master window: ${unmeasured.joinToString { it.identifier + if (it.boss || it.worldBoss) " (boss)" else "" }}")
  }

  /** Land of the species' habitat, kept to its spawn window where any of it qualifies. */
  private fun sampleHabitats(generated: GeneratedWorld, thin: List<Bestia>, out: HashMap<Long, Home>) {
    val config = generated.config
    val temperature = temperatureOf(generated)
    val biomes = generated.world.layers.require<IntLayer>(LayerId.BIOME)
    val elevation = generated.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val meanAir = generated.world.layers.require<FloatLayer>(LayerId.TEMPERATURE)
    val metres = config.baseResolution.metresPerCell

    for (bestia in thin) {
      val habitat = bestia.habitat.split(',').map { Biome.valueOf(it) }.toSet()
      val cells = ArrayList<Pair<Int, Int>>()
      for (cellY in 0 until config.heightCells step CELL_STEP) {
        for (cellX in 0 until config.widthCells step CELL_STEP) {
          if (Biome.entries[biomes[cellX, cellY]] in habitat) cells.add(cellX to cellY)
        }
      }
      val low = bestia.temperatureMinCelsius
      val high = bestia.temperatureMaxCelsius
      val inWindow = if (low == null || high == null) cells else cells.filter { (x, y) -> meanAir[x, y] in low..high }
      val home = out.getOrPut(bestia.id) { Home("habitat") }

      for ((cellX, cellY) in inWindow.ifEmpty { cells }) {
        val ground = maxOf(elevation[cellX, cellY].toDouble(), config.seaLevel)
        home.places++
        sampleYear(temperature, (cellX + 0.5) * metres, (cellY + 0.5) * metres, ground, home)
      }
    }
  }

  private fun Bestia.lovesHeat(): Boolean {
    return element.name.startsWith("FIRE") || habitat.split(',').all { it in HOT_BIOMES }
  }

  private fun sampleYear(temperature: LocalTemperature, x: Double, y: Double, ground: Double, home: Home) {
    for (season in 0 until SAMPLES_PER_AXIS) {
      for (hour in 0 until SAMPLES_PER_AXIS) {
        val air = temperature.at(x, y, ground, season / SAMPLES_PER_AXIS.toDouble(), hour / SAMPLES_PER_AXIS.toDouble()).airCelsius
        home.air.add(air)
        if (hour in DAY_HOURS) home.dayAir.add(air)
      }
    }
  }

  private fun temperatureOf(generated: GeneratedWorld): LocalTemperature {
    return LocalTemperature.from(generated.world.layers, generated.config, generated.params.climate, generated.params.weather)
      ?: error("no climate layers")
  }

  private fun quantile(sorted: List<Double>, share: Double): Double {
    return sorted[((sorted.size - 1) * share).toInt()]
  }

  private fun readSpecies(): List<Bestia> {
    val mapper = ObjectMapper(YAMLFactory()).registerKotlinModule().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)

    return PathMatchingResourcePatternResolver().getResources("classpath:mob/*.yml").map { resource ->
      val dto = resource.inputStream.use { mapper.readValue(it, MobYmlDto::class.java) }
      Bestia(
        id = dto.id, identifier = dto.identifier, levelMin = dto.levelMin, levelMax = dto.levelMax,
        experienceReward = dto.experience, health = dto.health, mana = dto.mana, element = dto.element,
        habitat = dto.habitat.joinToString(",") { it.uppercase() }, corruptedOnly = dto.corruptedOnly, boss = dto.boss,
        spawnWeight = dto.spawnWeight, eventOnly = dto.eventOnly, worldBoss = dto.worldBoss, battlefield = dto.battlefield,
        temperatureMinCelsius = dto.temperatureMin, temperatureMaxCelsius = dto.temperatureMax,
      )
    }
  }

  private companion object {
    const val SAMPLES_PER_AXIS = 8
    const val OUTSIDE_SHARE = 0.05
    const val MIN_DENS = 20
    const val CELL_STEP = 4

    /** 9, 12 and 15 o'clock of the eight sampled hours. */
    val DAY_HOURS = 3..5

    /** Share of the days a heat lover spends below its cold edge; its nights are about twice as cold. */
    const val HEAT_LOVER_COLD_DAYS = 0.10

    val HOT_BIOMES = setOf("DESERT", "BADLANDS", "VOLCANIC_FIELD")
  }
}
