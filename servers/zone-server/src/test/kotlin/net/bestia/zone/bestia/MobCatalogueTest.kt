package net.bestia.zone.bestia

import net.bestia.zone.ai.domain.allAiDomains
import net.bestia.zone.ai.profile.AiProfileRegistry
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import net.bestia.zone.boot.ItemImporterBootRunner
import net.bestia.zone.boot.MobImporterBootRunner
import net.bestia.worldgen.core.WorldBoss
import net.bestia.zone.boot.SkillImporterBootRunner
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.essence.BossEssence
import net.bestia.zone.item.essence.EssenceEffect
import net.bestia.zone.item.essence.EssenceSum
import net.bestia.zone.item.essence.GemTier
import net.bestia.zone.movement.ecs.Speed
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Holds every mob YAML against the other catalogues. Most species are generated from bestia-docs, and the boot
 * only skips an unknown loot item with a log line, so a typo there would ship unnoticed.
 *
 * One instance for all tests, because it reads every mob file when it is made.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MobCatalogueTest {

  private val species = readSpecies()

  @Test
  fun `ids and identifiers are unique`() {
    assertEquals(species.size, species.map { it.id }.toSet().size, "two species share an id")
    assertEquals(species.size, species.map { it.identifier }.toSet().size, "two species share an identifier")
  }

  @Test
  fun `every learnset skill is in skills yml`() {
    val skills = readSkills().map { it.identifier }.toSet()

    val unknown = species.flatMap { mob -> mob.learnset.filter { it.skill !in skills }.map { "${mob.identifier}: ${it.skill}" } }

    assertEquals(emptyList(), unknown)
  }

  @Test
  fun `a species learns each skill once`() {
    val repeated = species.filter { mob -> mob.learnset.map { it.skill }.toSet().size != mob.learnset.size }.map { it.identifier }

    assertEquals(emptyList(), repeated)
  }

  @Test
  fun `every loot item is in items yml`() {
    val items = readItems().map { it.identifier }.toSet()

    val unknown = species.flatMap { mob -> mob.loot.filter { it.itemIdentifier !in items }.map { "${mob.identifier}: ${it.itemIdentifier}" } }

    assertEquals(emptyList(), unknown)
  }

  @Test
  fun `every compendium species has exactly one card, and every card shows one`() {
    val cardsBySpecies = readItems().filter { it.cardSpecies != null }.groupBy { it.cardSpecies!! }
    val compendium = species.filter { it.compendium }.map { it.identifier }.toSet()

    assertEquals(emptyList(), compendium.filter { cardsBySpecies[it]?.size != 1 }, "species without exactly one card")
    assertEquals(emptyList(), cardsBySpecies.keys.filter { it !in compendium }, "cards of no compendium species")
  }

  @Test
  fun `every compendium species drops its own card at the rarest chance`() {
    val cardOf = readItems().filter { it.cardSpecies != null }.associate { it.cardSpecies!! to it.identifier }

    val missing = species.filter { it.compendium }
      .filter { mob -> mob.loot.none { it.itemIdentifier == cardOf[mob.identifier] && it.chance == 1 } }
      .map { it.identifier }

    assertEquals(emptyList(), missing)
  }

  @Test
  fun `a species a den may place lives in a biome or on corrupted land`() {
    val homeless = species.filter { !it.eventOnly && !it.battlefield && !it.corruptedOnly && it.habitat.isEmpty() }
      .map { it.identifier }

    // An empty habitat means anywhere, which only the blob-like starter species of old wanted.
    assertEquals(emptyList(), homeless)
  }

  @Test
  fun `a wild species fights with at most the active skills its tier allows`() {
    val tooMany = species.filter { mob -> mob.learnset.count { it.active } > MAX_ACTIVE_ATTACKS }.map { it.identifier }

    assertEquals(emptyList(), tooMany)
    assertTrue(species.any { mob -> mob.learnset.any { it.active } }, "no species fights with a skill at all")
  }

  /** A new master has to be able to run down everything it meets, see bestia-design.md in the docs. */
  @Test
  fun `every wild species of the starter country is slower than a master`() {
    val starters = species.filter { !it.eventOnly && (it.levelMin + it.levelMax) / 2 <= STARTER_LEVEL }

    val tooFast = starters.filter { it.moveSpeed > STARTER_MAX_SPEED }.map { "${it.identifier}: ${it.moveSpeed}" }

    assertTrue(starters.any { it.identifier == "blob" }, "the blob is a starter species")
    assertTrue(STARTER_MAX_SPEED < Speed.MASTER_SPEED)
    assertEquals(emptyList(), tooFast)
  }

  @Test
  fun `past the starter country some species outrun a master and some do not`() {
    val speeds = species.associate { it.identifier to it.moveSpeed }

    assertTrue(speeds.getValue("stormstrider") > Speed.MASTER_SPEED)
    assertTrue(speeds.getValue("snapvine") < Speed.MASTER_SPEED)
  }

  @Test
  fun `every species that takes orders has an AI profile to follow them with`() {
    val profiles = AiProfileRegistry(allAiDomains()).apply { load() }

    val mindless = species.filter { !it.jobs.isNullOrEmpty() && it.ai?.let(profiles::get) == null }

    assertEquals(emptyList(), mindless.map { it.identifier })
  }

  /** A design decision: a new species replaces an old one rather than adding to the count. */
  @Test
  fun `exactly a hundred and five regular species`() {
    val regular = species.filter { !it.eventOnly && !it.worldBoss && it.compendium }

    assertEquals(105, regular.size)
  }

  @Test
  fun `every world boss of the history is a world-boss species of the same level`() {
    val byIdentifier = species.associateBy { it.identifier }

    val wrong = WorldBoss.entries.filter { boss ->
      val mob = byIdentifier[boss.identifier]
      mob == null || !mob.worldBoss || mob.levelMin != boss.level || mob.levelMax != boss.level
    }

    assertEquals(emptyList(), wrong)
    assertEquals(WorldBoss.entries.size, species.count { it.worldBoss }, "a world-boss species the history never wakes")
  }

  @Test
  fun `every essence applies at every gem`() {
    val broken = species.mapNotNull { mob -> mob.essence?.let { mob.identifier to it } }.flatMap { (identifier, essence) ->
      GemTier.entries.mapNotNull { tier ->
        val context = StatusValueRecalcContext(BaseStatusValues(1, 1, 1, 1, 1, 1), baseSpeed = 1f)
        val sum = EssenceSum(essence.target, essence.pointsIn(tier), tier)
        runCatching { essence.effect.apply(context, sum) }.exceptionOrNull()?.let { "$identifier at $tier: $it" }
      }
    }

    assertEquals(emptyList(), broken)
  }

  @Test
  fun `an essence that names an attack names one in skills yml`() {
    val skills = readSkills().map { it.identifier }.toSet()
    val namesAnAttack = setOf(EssenceEffect.LEARNED_TRICK, EssenceEffect.REFLEX)

    val unknown = species.mapNotNull { it.essence }.filter { it.effect in namesAnAttack && it.target !in skills }

    assertEquals(emptyList(), unknown)
  }

  @Test
  fun `a boss essence belongs to a boss and names its own group`() {
    val wrong = species.filter { it.essence?.effect == EssenceEffect.BOSS }.filter { mob ->
      val essence = mob.essence!!
      val named = BossEssence.entries.find { it.name == essence.target }
      !(mob.boss || mob.worldBoss) || named == null || named.group != essence.group
    }

    assertEquals(emptyList(), wrong.map { it.identifier })
  }

  private fun mapper(): ObjectMapper {
    return ObjectMapper(YAMLFactory())
      .registerKotlinModule()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
  }

  private fun readSpecies(): List<MobImporterBootRunner.MobYmlDto> {
    return PathMatchingResourcePatternResolver().getResources("classpath:mob/*.yml").map { resource ->
      resource.inputStream.use { mapper().readValue(it, MobImporterBootRunner.MobYmlDto::class.java) }
    }
  }

  private fun readSkills(): List<SkillImporterBootRunner.SkillYmlDto> {
    return ClassPathResource("skills.yml").inputStream.use {
      mapper().readValue(it, SkillImporterBootRunner.SkillsYmlFile::class.java).skills
    }
  }

  private fun readItems(): List<ItemImporterBootRunner.ItemYamlDto> {
    return ClassPathResource("items.yml").inputStream.use {
      mapper().readValue(it, ItemImporterBootRunner.ItemsYmlFile::class.java).items
    }
  }

  private companion object {
    /** A boss, the highest tier, fights with four (`bestia_blueprint.yaml` tiers). */
    const val MAX_ACTIVE_ATTACKS = 4

    /** Where `wild-spawn.bands` in application.yml ends the starter country. */
    const val STARTER_LEVEL = 9
    const val STARTER_MAX_SPEED = 3.4f
  }
}
