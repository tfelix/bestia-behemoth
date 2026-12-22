package net.bestia.zone.worldboss.agenda

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import net.bestia.zone.bestia.BestiaCatalogue
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.io.InputStream

/** The routines of `world-boss-routines.yml`. A mistake in the file stops the boot. */
@Component
class BossRoutines(private val bestias: BestiaCatalogue) {

  private class FileDto(val bosses: List<BossRoutine>)

  private val bySpecies = LinkedHashMap<String, BossRoutine>()

  @PostConstruct
  fun load() {
    load(ClassPathResource(RESOURCE).inputStream)
    LOG.info { "Loaded the routines of ${bySpecies.size} world boss(es)" }
  }

  internal fun load(source: InputStream) {
    val mapper = JsonMapper.builder(YAMLFactory())
      .addModule(kotlinModule())
      .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
      .build()

    source.use { mapper.readValue(it, FileDto::class.java) }.bosses.forEach(::register)
  }

  /** @throws IllegalArgumentException for a species without a routine, which no world boss is */
  fun of(bestiaId: Long): BossRoutine {
    val species = bestias.byId(bestiaId).identifier

    return requireNotNull(bySpecies[species]) { "$RESOURCE has no routine for $species" }
  }

  fun all(): Collection<BossRoutine> {
    return bySpecies.values
  }

  private fun register(routine: BossRoutine) {
    val species = routine.species
    val hours = routine.day.map { it.from }
    val raids = routine.raids

    require(species !in bySpecies) { "$RESOURCE names $species twice" }
    require(hours.isNotEmpty() && hours == hours.distinct().sorted() && hours.all { it in 0..23 }) {
      "$RESOURCE: the day of $species needs hours from 0 to 23 in order, not $hours"
    }
    require(routine.day.all { it.does.isRoutine }) { "$RESOURCE: $species does something that is no part of a day" }
    require(routine.day.any { it.does == BossActivity.REST }) { "$RESOURCE: $species never rests, so it would never heal" }
    require(routine.territoryMetres in MIN_TERRITORY..MAX_TERRITORY) {
      "$RESOURCE: the territory of $species is ${routine.territoryMetres} m, not $MIN_TERRITORY to $MAX_TERRITORY"
    }
    require(raids.minDays in 1..raids.maxDays && raids.buildings in 1..MAX_BUILDINGS) {
      "$RESOURCE: $species has impossible raids: $raids"
    }

    bySpecies[species] = routine
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val RESOURCE = "world-boss-routines.yml"
    const val MIN_TERRITORY = 100.0

    /** One node has to simulate the whole territory, see `WorldBossLairService.grounds`. */
    const val MAX_TERRITORY = 1_500.0

    /** Their ids are stored in one column. */
    const val MAX_BUILDINGS = 10
  }
}
