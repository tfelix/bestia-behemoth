package net.bestia.zone.townsfolk.knowledge

import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import net.bestia.worldgen.core.EventKind
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service

/**
 * How many ways there are to say each thing the history logged, and with which words filled in.
 *
 * Behaviour configuration rather than content: the phrasings themselves live in the client's
 * translation file, and what is held here is only what the server has to know to *choose* one and fill
 * it. That split is the same one `dialogs.yml` makes, and for the same reason - a sentence on the
 * server is a sentence in one language forever.
 *
 * Refuses to load a catalogue missing an `EventKind`. An unvoiced kind is an entire class of event
 * absent from every conversation in the world, which a player would find long before a developer did.
 */
@Service
class HistoryLineCatalogue {

  private val byKind = LinkedHashMap<EventKind, HistoryLine>()
  private val byLegend = LinkedHashMap<LegendKind, HistoryLine>()

  @PostConstruct
  fun load() {
    val mapper = JsonMapper.builder(YAMLFactory()).addModule(kotlinModule()).build()
    val file = mapper.readValue(ClassPathResource(RESOURCE).inputStream, DialogueYmlDto::class.java)

    // Names only; the bands themselves are Era's. Repeating them in the file is what lets the build
    // check the client has a row for each, and this is what stops the two lists drifting apart.
    require(file.eras == Era.entries.map { it.key }) {
      "$RESOURCE lists eras ${file.eras}, but Era declares ${Era.entries.map { it.key }}"
    }

    file.events.forEach { (kind, dto) -> register(kind, dto) }

    val unvoiced = EventKind.entries - byKind.keys
    require(unvoiced.isEmpty()) {
      "$RESOURCE says nothing about ${unvoiced.joinToString(", ") { it.name }}, so nobody in the world " +
        "could ever mention one. Give each a phrasing, or a reason not to."
    }

    file.legends.forEach { (kind, dto) -> byLegend[kind] = lineOf(kind.name, dto) }

    val untold = LegendKind.entries - byLegend.keys
    require(untold.isEmpty()) {
      "$RESOURCE has no legend phrasing for ${untold.joinToString(", ") { it.name }}"
    }

    LOG.info { "Loaded phrasings for ${byKind.size} event kinds and ${byLegend.size} legend kinds" }
  }

  fun of(kind: EventKind): HistoryLine {
    return byKind[kind] ?: throw IllegalStateException("No phrasing for $kind; the boot check should have caught it")
  }

  fun of(kind: LegendKind): HistoryLine {
    return byLegend[kind] ?: throw IllegalStateException("No phrasing for legend $kind; the boot check should have caught it")
  }

  fun all(): Map<EventKind, HistoryLine> {
    return byKind
  }

  private fun register(kind: EventKind, dto: LineDto) {
    byKind[kind] = lineOf(kind.name, dto)
  }

  private fun lineOf(kind: String, dto: LineDto): HistoryLine {
    require(dto.variants >= 1) { "$kind is declared with ${dto.variants} phrasings, so it can never be said" }

    val unknown = dto.slots - KNOWN_SLOTS
    require(unknown.isEmpty()) {
      "$kind declares slots ${unknown.joinToString(", ")}, which nothing can supply. Known: $KNOWN_SLOTS"
    }

    return HistoryLine(dto.variants, dto.slots.toSet())
  }

  private data class DialogueYmlDto(
    val events: Map<EventKind, LineDto> = emptyMap(),
    val legends: Map<LegendKind, LineDto> = emptyMap(),
    val eras: List<String> = emptyList(),
    /**
     * Not read here - `ConversationLineCatalogue` owns that section - but named so that this stays the
     * strict reader of the file. Unknown top-level keys still fail, which is how a typo'd section name
     * is caught rather than silently ignored by both readers.
     */
    val conversation: Map<String, LineDto> = emptyMap(),
  )

  private data class LineDto(
    val variants: Int = 1,
    val slots: List<String> = emptyList(),
  )

  companion object {
    private const val RESOURCE = "townsfolk/dialogue.yml"

    /** Every slot [HistoryKnowledge], [LegendKnowledge] and [LineageClaims] can produce. Anything else is a typo in the catalogue. */
    val KNOWN_SLOTS = setOf(
      HistoryKnowledge.SLOT_PLACE,
      HistoryKnowledge.SLOT_CIV,
      HistoryKnowledge.SLOT_FIGURE,
      HistoryKnowledge.SLOT_ARTIFACT,
      HistoryKnowledge.SLOT_YEAR,
      HistoryKnowledge.SLOT_ERA,
      HistoryKnowledge.SLOT_FOE,
      HistoryKnowledge.SLOT_DEITY,
      HistoryKnowledge.SLOT_CULT,
      HistoryKnowledge.SLOT_MONSTER,
      LegendKnowledge.SLOT_DIRECTION,
      LegendKnowledge.SLOT_SEED,
      LegendKnowledge.SLOT_SLAYER,
      LineageClaims.SLOT_HOUSE,
    )

    private val LOG = KotlinLogging.logger { }
  }
}
