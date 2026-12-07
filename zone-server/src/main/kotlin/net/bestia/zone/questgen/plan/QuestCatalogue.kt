package net.bestia.zone.questgen.plan

import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import jakarta.annotation.PostConstruct
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.questgen.seed.QuestSeed
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service

/**
 * Every quest shape a designer can change, read from `quest-steps.yml` and `quest-motifs.yml`. A single quest
 * never has code of its own. A file the planner could not use is refused at boot.
 */
@Service
class QuestCatalogue {

  /** One thing a player does. [needs] and [gives] are plain statements such as `knows:site`. */
  data class StepPattern(
    val id: String,
    val kind: ObjectiveKind,
    val binds: BindSlot,
    val needs: Set<String>,
    val gives: Set<String>,
    val tension: Int,
    /** The key of the step's line in the log. Null for a step the client words from its item. */
    val text: String?,
    /** What the step asks of the player, in words for the text job. Null for a step no text is written for. */
    val brief: String?,
    /** Whether every master counts for itself or all fill one counter. */
    val scope: ObjectiveScope,
  )

  data class Motif(
    val id: String,
    val seed: QuestSeed.Kind,
    val goal: String,
    val steps: List<StepPattern>,
    val title: String,
    /** What the giver speaks about, in words for the text job. Null for a quest nobody tells of. */
    val offer: String?,
    val decide: Decide?,
  )

  /** @param required true when the choice is the quest's payoff: a world that cannot hold it gets no quest. */
  data class Decide(val text: String, val tension: Int, val choices: List<Choice>, val required: Boolean)

  /** [then] are the steps that follow the choice, all at once; none ends the quest. */
  data class Choice(val id: String, val text: String, val then: List<StepPattern>)

  private var motifBySeed: Map<QuestSeed.Kind, Motif> = emptyMap()

  fun motifFor(seed: QuestSeed.Kind): Motif? {
    return motifBySeed[seed]
  }

  fun motif(id: String): Motif? {
    return motifBySeed.values.firstOrNull { it.id == id }
  }

  /** A step pattern by its id, among the steps of every motif and of every choice. */
  fun step(id: String): StepPattern? {
    return motifBySeed.values
      .flatMap { motif -> motif.steps + motif.decide?.choices.orEmpty().flatMap { it.then } }
      .firstOrNull { it.id == id }
  }

  @PostConstruct
  fun load() {
    val mapper = JsonMapper.builder(YAMLFactory()).addModule(kotlinModule()).build()
    val steps = mapper.readValue(ClassPathResource(STEPS).inputStream, StepsFile::class.java).steps
      .mapValues { (id, dto) ->
        require(dto.tension in 1..MAX_TENSION) { "$STEPS: '$id' has tension ${dto.tension}, wanted 1 to $MAX_TENSION" }
        StepPattern(id, dto.kind, dto.binds, dto.needs.toSet(), dto.gives.toSet(), dto.tension, dto.text, dto.brief, dto.scope)
      }

    fun stepOf(motif: String, id: String): StepPattern {
      return requireNotNull(steps[id]) { "$MOTIFS: '$motif' names step '$id', which $STEPS does not have" }
    }

    motifBySeed = mapper.readValue(ClassPathResource(MOTIFS).inputStream, MotifsFile::class.java).motifs
      .map { (id, dto) ->
        val decide = dto.decide?.let { decide ->
          require(decide.choices.size >= 2) { "$MOTIFS: '$id' offers fewer than two choices, so nothing is decided" }
          val choices = decide.choices.map { (choice, c) -> Choice(choice, c.text, c.then.map { stepOf(id, it) }) }
          Decide(decide.text, decide.tension, choices, decide.required)
        }
        val motif = Motif(id, dto.seed, dto.goal, dto.steps.map { stepOf(id, it) }, dto.title, dto.offer, decide)
        require(motif.steps.any { motif.goal in it.gives }) { "$MOTIFS: no step of '$id' gives its goal '${motif.goal}'" }
        motif
      }
      .associateBy { it.seed }
  }

  private class StepsFile(val steps: Map<String, StepDto> = emptyMap())

  private class StepDto(
    val kind: ObjectiveKind,
    val binds: BindSlot,
    val needs: List<String> = emptyList(),
    val gives: List<String> = emptyList(),
    val tension: Int,
    val text: String? = null,
    val brief: String? = null,
    val scope: ObjectiveScope = ObjectiveScope.PERSONAL,
  )

  private class MotifsFile(val motifs: Map<String, MotifDto> = emptyMap())

  private class MotifDto(
    val seed: QuestSeed.Kind,
    val goal: String,
    val steps: List<String>,
    val title: String,
    val offer: String? = null,
    val decide: DecideDto? = null,
  )

  private class DecideDto(val text: String, val tension: Int, val choices: Map<String, ChoiceDto>, val required: Boolean = false)

  /** One step or a list of them may follow a choice. */
  private class ChoiceDto(
    val text: String,
    @JsonFormat(with = [JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY]) val then: List<String> = emptyList(),
  )

  private companion object {
    const val STEPS = "quest-steps.yml"
    const val MOTIFS = "quest-motifs.yml"
    const val MAX_TENSION = 3
  }
}
