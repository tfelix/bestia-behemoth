package net.bestia.zone.bestia

import org.springframework.stereotype.Service
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.persistence.BestiaRepository
import net.bestia.zone.bestia.persistence.BestiaSkillRepository
import net.bestia.zone.bestia.persistence.LearnedSkill
import net.bestia.zone.weather.ComfortWindow
import net.bestia.zone.weather.SpeciesComfort
import net.bestia.zone.weather.SpeciesWeatherTaste
import net.bestia.zone.weather.WeatherTaste
import net.bestia.worldgen.climate.WeatherKind

/**
 * The species catalogue, read once instead of per creature.
 *
 * ### Why this exists
 *
 * [net.bestia.zone.spawn.BestiaEntitySpawner] used to call [BestiaRepository.findByIdOrThrow] on every single spawn, and
 * `BestiaRepository` is a plain `JpaRepository` with no cache - so **every creature entering the world cost a
 * synchronous SELECT on the tick thread, inside the world lock**. At one den restocking one creature per
 * quarter second that was survivable, which is why it went unnoticed. It stops being survivable the moment
 * anything spawns creatures in bulk.
 *
 * ### Why a plain map is enough
 *
 * The catalogue is immutable for the life of the process: `MobImporterBootRunner` writes it at `@Order(102)`
 * and nothing edits a `bestia` row afterwards. So there is no invalidation to get wrong, and none of the
 * per-entry expiry a cache would bring.
 *
 * Loaded lazily rather than from a boot runner, the way `WildSpawnerService.dens` is: the first reader is
 * `WildSpawnerBootRunner` at `@Order(105)`, comfortably after the importer and strictly before the tick loop
 * starts. A caller that somehow arrives earlier gets an honest empty catalogue and a
 * [BestiaNotFoundException], not a silently wrong answer.
 *
 * ### Holding detached entities is safe here, and would not always be
 *
 * These [Bestia] instances outlive their session, so touching a lazy `@OneToMany` on one throws. That is
 * fine because nothing on any runtime path does: loot goes through `MobLootSpawner`'s own
 * drop table, and the learnset through [learnset]. **A new field that is a collection must not be
 * read through this catalogue.**
 */
@Service
class BestiaCatalogue(
  private val bestiaRepository: BestiaRepository,
  private val bestiaSkillRepository: BestiaSkillRepository,
) : SpeciesComfort, SpeciesWeatherTaste {

  /**
   * Sorted by id, because `WildSpawnerService` draws a species from this list by index against a seeded
   * hash - an unstable order would hand the same den a different species on the next boot.
   */
  private val ordered: List<Bestia> by lazy {
    bestiaRepository.findAll().sortedBy { it.id }
  }

  private val byId: Map<Long, Bestia> by lazy {
    ordered.associateBy { it.id }
  }

  private val byIdentifier: Map<String, Bestia> by lazy {
    ordered.associateBy { it.identifier }
  }

  /** Loads the species and their learnsets at boot, so no lookup on the tick reaches the database. */
  fun warmUp() {
    attackLevels.size
  }

  fun all(): List<Bestia> {
    return ordered
  }

  fun byId(id: Long): Bestia {
    return byId[id] ?: throw BestiaNotFoundException(id)
  }

  /** Like [byId], for a caller that has its own answer for an unknown species. */
  fun find(id: Long): Bestia? {
    return byId[id]
  }

  override fun comfortWindowOf(speciesId: Long): ComfortWindow? {
    val species = find(speciesId) ?: return null
    val low = species.comfortMinCelsius ?: return null
    val high = species.comfortMaxCelsius ?: return null

    return ComfortWindow(low, high)
  }

  override fun weatherTasteOf(speciesId: Long): WeatherTaste? {
    return weatherTastes[speciesId]
  }

  // Parsed once: exposure asks for every owned bestia on every weighing.
  private val weatherTastes: Map<Long, WeatherTaste> by lazy {
    ordered
      .filter { it.weatherLikes.isNotEmpty() || it.weatherDislikes.isNotEmpty() }
      .associate { it.id to WeatherTaste(weatherKindsOf(it.weatherLikes), weatherKindsOf(it.weatherDislikes)) }
  }

  private fun weatherKindsOf(names: String): Set<WeatherKind> {
    return names.split(',').filter { it.isNotEmpty() }.map { WeatherKind.valueOf(it) }.toSet()
  }

  // Loaded as plain values, because the cached species cannot load its own `skills`.
  private val learnsets: Map<Long, List<LearnedSkill>> by lazy {
    bestiaSkillRepository.findAllLearned().groupBy { it.bestiaId }
  }

  fun learnset(bestiaId: Long): List<LearnedSkill> {
    return learnsets[bestiaId] ?: emptyList()
  }

  /** The part of the learnset a creature of [level] has learned: everything gated at or below it. */
  fun learnsetUpTo(bestiaId: Long, level: Int): List<LearnedSkill> {
    return learnset(bestiaId).filter { it.requiredLevel <= level }
  }

  // The lowest level any species learns each attack at. The GM bestia learns every attack at level 1 to try them.
  private val attackLevels: Map<Long, Int> by lazy {
    val gmSpeciesId = byIdentifier[GM_SPECIES]?.id
    learnsets.filterKeys { it != gmSpeciesId }.values.flatten()
      .groupBy { it.skillId }
      .mapValues { (_, rows) -> rows.minOf { it.requiredLevel } }
  }

  /**
   * The level a bestia has to reach to learn [skillId] from a scroll: the lowest any species learns it at. Null for
   * a skill no species learns, which is no bestia attack.
   */
  fun attackLevelOf(skillId: Long): Int? {
    return attackLevels[skillId]
  }

  fun byIdentifier(identifier: String): Bestia {
    return byIdentifier[identifier] ?: throw BestiaNotFoundException(identifier)
  }

  companion object {
    /** The `identifier` in `mob/gm-bestia.yml`: the GM test species, which knows every attack. */
    const val GM_SPECIES = "gm_bestia"
  }
}
