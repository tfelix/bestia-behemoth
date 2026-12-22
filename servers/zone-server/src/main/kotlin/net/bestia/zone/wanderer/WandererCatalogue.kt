package net.bestia.zone.wanderer

import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.io.InputStream

/** The written characters and companies of `wanderers.yml`. A mistake in the file stops the boot. */
@Component
class WandererCatalogue {

  private val characters = LinkedHashMap<String, WandererCharacter>()
  private val companies = LinkedHashMap<String, WanderingCompany>()

  @PostConstruct
  fun load() {
    load(ClassPathResource(RESOURCE).inputStream)
    LOG.info { "Loaded ${companies.size} wandering company(s) with ${characters.size} character(s)" }
  }

  internal fun load(source: InputStream) {
    val mapper = JsonMapper.builder(YAMLFactory())
      .addModule(kotlinModule())
      .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
      .build()
    val file = source.use { mapper.readValue(it, FileDto::class.java) }

    file.characters.forEach { register(it) }
    file.companies.forEach { register(it) }

    val idle = characters.keys - companies.values.flatMap { it.members }.toSet()
    require(idle.isEmpty()) { "$RESOURCE: $idle travel with no company, so nobody can ever meet them" }
  }

  fun companies(): Collection<WanderingCompany> {
    return companies.values
  }

  fun company(id: String): WanderingCompany? {
    return companies[id]
  }

  fun character(id: String): WandererCharacter? {
    return characters[id]
  }

  private fun register(character: WandererCharacter) {
    val id = character.id
    require(id !in characters) { "$RESOURCE names the character $id twice" }
    require(ID.matches(id)) { "$RESOURCE: '$id' is no id; the translation keys are built from it" }
    require(character.name.isNotBlank()) { "$RESOURCE: $id has no name" }
    require(character.level >= 1) { "$RESOURCE: $id has level ${character.level}" }

    (character.stories + character.riddles.map { it.id }).forEach {
      require(PART.matches(it)) { "$RESOURCE: $id has a story or riddle '$it', which makes no translation key" }
    }
    require(character.stories.toSet().size == character.stories.size) { "$RESOURCE: $id tells a story twice" }
    require(character.riddles.distinctBy { it.id }.size == character.riddles.size) { "$RESOURCE: $id has a riddle twice" }
    character.riddles.forEach {
      require(it.answers in 2..MAX_ANSWERS && it.right in 1..it.answers) {
        "$RESOURCE: riddle ${it.id} of $id has ${it.answers} answers and says number ${it.right} is right"
      }
    }

    characters[id] = character
  }

  private fun register(company: WanderingCompany) {
    val id = company.id
    require(id !in companies) { "$RESOURCE names the company $id twice" }
    require(ID.matches(id)) { "$RESOURCE: '$id' is no id; the translation keys are built from it" }
    require(company.members.isNotEmpty()) { "$RESOURCE: nobody travels with $id" }
    require(company.pace in 0.5..MAX_PACE) { "$RESOURCE: $id walks ${company.pace} tiles a second, not 0.5 to $MAX_PACE" }
    require(company.agenda.isNotEmpty()) { "$RESOURCE: $id has no agenda" }

    company.agenda.forEachIndexed { index, stop ->
      require(stop.activities.isNotEmpty() && stop.tiers.isNotEmpty()) {
        "$RESOURCE: stop $index of $id needs an activity and a kind of place"
      }
      require(stop.minStayHours in 1..stop.maxStayHours) {
        "$RESOURCE: stop $index of $id stays ${stop.minStayHours} to ${stop.maxStayHours} hours"
      }
    }

    company.members.forEach { requireMember(company, it) }
    companies[id] = company
  }

  private fun requireMember(company: WanderingCompany, member: String) {
    val character = requireNotNull(characters[member]) { "$RESOURCE: ${company.id} travels with unknown $member" }
    require(companies.values.none { member in it.members }) { "$RESOURCE: $member travels with two companies" }

    val activities = company.agenda.flatMap { it.activities }.toSet()
    val needed = CharacterLine.entries.toMutableSet()
    if (company.members.size == 1) needed -= CharacterLine.MOURNING
    if (Activity.REST !in activities) needed -= CharacterLine.RESTING
    if (character.riddles.isEmpty()) {
      needed -= setOf(CharacterLine.RIDDLE_RIGHT, CharacterLine.RIDDLE_ENOUGH)
    }

    val counted = character.lines.filterValues { it >= 1 }.keys
    require(counted == needed) {
      "$RESOURCE: $member needs exactly the lines $needed, but has $counted"
    }
  }

  private data class FileDto(
    val characters: List<WandererCharacter> = emptyList(),
    val companies: List<WanderingCompany> = emptyList(),
  )

  private companion object {
    const val RESOURCE = "wanderers.yml"

    /** `WandererTopics` keeps this many ids per riddle. */
    const val MAX_ANSWERS = 6

    /** Under the 4 tiles a second a body walks. */
    const val MAX_PACE = 3.5

    val ID = Regex("[a-z][a-z0-9_]*")
    val PART = Regex("[A-Z][A-Z0-9_]*")
    val LOG = KotlinLogging.logger { }
  }
}
