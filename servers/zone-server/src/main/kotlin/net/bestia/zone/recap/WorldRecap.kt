package net.bestia.zone.recap

import net.bestia.bus.contract.ZoneAnswer.Fact
import net.bestia.bus.contract.ZoneAnswer.GameDay
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.gamelog.Derivation
import net.bestia.zone.gamelog.Highlight
import net.bestia.zone.gamelog.Tally
import net.bestia.zone.gamelog.persistence.GameLogReader
import net.bestia.zone.gamelog.persistence.GameLogReader.HighlightRow
import net.bestia.zone.gamelog.persistence.GameLogReader.Standing
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.recap.RecapRecord.Measure
import net.bestia.zone.world.time.BestiaDateTime
import org.springframework.stereotype.Service

/** Turns what was counted in a world into the facts told about it. The web client words them. */
@Service
class WorldRecap(
  private val reader: GameLogReader,
  private val bestias: BestiaCatalogue,
  private val items: ItemTemplateRegistry,
  private val recipes: RecipeRegistry,
) {

  /** What everybody may be told of the world. */
  fun ofWorld(worldId: Long): List<Fact> {
    val highlights = reader.highlights(worldId)
    val chronicle = Chronicle(highlights)
    return RecapRecord.entries.filterNot { it.shameful }.flatMap { records(worldId, it, places = 1, chronicle) } +
      crowds(worldId, chronicle) + lasting(highlights, chronicle) + firsts(RecapHeadlines.of(highlights), chronicle)
  }

  /** Every number of the running world, for a GM. */
  fun ofWorldInFull(worldId: Long): List<Fact> {
    val highlights = reader.highlights(worldId)
    val chronicle = Chronicle(highlights)
    return RecapRecord.entries.flatMap { records(worldId, it, PLACES_FOR_GM, chronicle) } +
      crowds(worldId, chronicle) + lasting(highlights, chronicle) + firsts(highlights, chronicle)
  }

  /** What [masterId] itself did, the shameful included. */
  fun ofMaster(worldId: Long, masterId: Long): List<Fact> {
    val tallies = reader.talliesOf(worldId, masterId)
    val highlights = reader.highlights(worldId)
    val own = RecapRecord.entries.mapNotNull { record ->
      val rows = tallies[record.tally].orEmpty()
      if (rows.isEmpty()) return@mapNotNull null
      val standing = when (record.measure) {
        Measure.SUM -> Standing(masterId, rows.sumOf { it.amount })
        Measure.HIGHEST -> rows.first()
        Measure.DIFFERENT -> Standing(masterId, rows.size.toLong())
      }
      record to standing
    }

    val chronicle = Chronicle(highlights)
    chronicle.lookFor(listOf(masterId))
    return own.map { (record, standing) -> factOf(record, standing, place = 0, chronicle) } +
      firsts(highlights.filter { it.ownerId == masterId && !it.highlight.ofGuild }, chronicle)
  }

  private fun records(worldId: Long, record: RecapRecord, places: Int, chronicle: Chronicle): List<Fact> {
    val standings = when (record.measure) {
      Measure.SUM -> reader.highestSums(worldId, record.tally, places)
      Measure.HIGHEST -> reader.highestRows(worldId, record.tally, places)
      Measure.DIFFERENT -> reader.mostSubjects(worldId, record.tally, places)
    }
    chronicle.look(record.tally, standings.map { it.ownerId })
    return standings.mapIndexed { index, standing -> factOf(record, standing, index + 1, chronicle) }
  }

  private fun factOf(record: RecapRecord, standing: Standing, place: Int, chronicle: Chronicle): Fact {
    return Fact(
      kind = record.name,
      holders = listOf(chronicle.of(record.tally, standing.ownerId)),
      subject = standing.subject?.let { subjectOf(record.subject, it) },
      amount = standing.amount,
      place = place,
    )
  }

  /** What many had and few did, and who was there until the end. */
  private fun crowds(worldId: Long, chronicle: Chronicle): List<Fact> {
    val facts = mutableListOf<Fact>()
    for ((tally, rarest, commonest) in CROWDS) {
      val owners = reader.ownersPerSubject(worldId, tally).toList().sortedWith(compareBy({ it.second }, { it.first }))
      if (owners.size < 2) continue

      facts += crowd(worldId, tally, rarest, owners.first(), chronicle)
      facts += crowd(worldId, tally, commonest, owners.last(), chronicle)
    }

    val lastDay = reader.highestRows(worldId, Tally.LAST_SEEN, places = 1).firstOrNull()?.amount ?: return facts
    val present = reader.highestRows(worldId, Tally.LAST_SEEN, MOST_WITNESSES).filter { it.amount == lastDay }.map { it.ownerId }
    chronicle.look(Tally.LAST_SEEN, present)
    facts += Fact(LAST_DAY, present.map { chronicle.of(Tally.LAST_SEEN, it) }, amount = present.size.toLong(), day = dayOf(lastDay))
    return facts
  }

  private fun crowd(worldId: Long, tally: Tally, kind: String, subject: Pair<String, Long>, chronicle: Chronicle): Fact {
    val some = reader.ownersOf(worldId, tally, subject.first, NAMED_IN_CROWD)
    chronicle.look(tally, some)
    return Fact(kind, some.map { chronicle.of(tally, it) }, subject = subject.first, amount = subject.second)
  }

  private fun lasting(highlights: List<HighlightRow>, chronicle: Chronicle): List<Fact> {
    val oldestTown = highlights.firstOrNull { it.highlight == Highlight.TOWN_FOUNDED && it.endedGameDay == null }
    val lastDay = highlights.maxOfOrNull { it.endedGameDay ?: it.gameDay } ?: return emptyList()
    val longestHeld = highlights.filter { it.highlight == Highlight.STRONGHOLD_HELD }
      .maxByOrNull { (it.endedGameDay ?: lastDay) - it.gameDay }

    return listOfNotNull(
      oldestTown?.let { firstOf(it, listOf(it), chronicle).copy(kind = OLDEST_TOWN) },
      longestHeld?.let {
        firstOf(it, listOf(it), chronicle).copy(kind = LONGEST_HELD_STRONGHOLD, amount = (it.endedGameDay ?: lastDay) - it.gameDay)
      },
    )
  }

  /** Those who share a highlight, as everybody who beat a world boss does, stand in one fact. */
  private fun firsts(rows: List<HighlightRow>, chronicle: Chronicle): List<Fact> {
    return rows.groupBy { it.highlight to it.subject }.values.map { firstOf(it.first(), it, chronicle) }
  }

  private fun firstOf(row: HighlightRow, all: List<HighlightRow>, chronicle: Chronicle): Fact {
    val kind = SubjectKind.of(row.highlight)
    val isBredInDetail = row.subject == Derivation.ONLY && kind == SubjectKind.SPECIES
    return Fact(
      kind = row.highlight.name,
      holders = all.map { chronicle.of(it.highlight, it.ownerId) },
      subject = subjectOf(kind, if (isBredInDetail) row.detail.orEmpty() else row.subject),
      name = row.detail.takeUnless { isBredInDetail },
      day = dayOf(row.gameDay),
      place = chronicle.placeOf(row),
    )
  }

  private fun subjectOf(kind: SubjectKind, stored: String): String? {
    val id = stored.toLongOrNull()
    return when (kind) {
      SubjectKind.NONE -> null
      SubjectKind.PLAIN -> stored
      SubjectKind.SPECIES -> if (id == null) stored else bestias.find(id)?.identifier
      SubjectKind.ITEM -> id?.let(items::identifierOf)
      SubjectKind.RECIPE -> id?.let(recipes::of)?.let { recipe ->
        recipe.output?.itemId?.let(items::identifierOf) ?: recipe.identifier
      }
    }
  }

  /**
   * Who the ids behind the facts are, and which of its kind something was. A deleted master has no name any more, and
   * is told of without one.
   *
   * @property highlights all of the world, ordered by the day they happened
   */
  private inner class Chronicle(private val highlights: List<HighlightRow>) {
    private val guilds = highlights.filter { it.highlight == Highlight.GUILD_FOUNDED }.associate { it.ownerId to it.detail.orEmpty() }
    private val masters = HashMap(reader.masterNames(highlights.filterNot { it.highlight.ofGuild }.map { it.ownerId }))

    fun look(tally: Tally, owners: List<Long>) {
      if (!tally.ofGuild) lookFor(owners)
    }

    fun lookFor(masterIds: List<Long>) {
      masters += reader.masterNames(masterIds - masters.keys)
    }

    /** Every town, guild and Stronghold is written down, not only the first one. */
    fun placeOf(row: HighlightRow): Int {
      if (row.highlight !in IN_SERIES) return 1
      return highlights.filter { it.highlight == row.highlight }.indexOf(row) + 1
    }

    fun of(tally: Tally, ownerId: Long): String {
      return (if (tally.ofGuild) guilds[ownerId] else masters[ownerId]).orEmpty()
    }

    fun of(highlight: Highlight, ownerId: Long): String {
      return (if (highlight.ofGuild) guilds[ownerId] else masters[ownerId]).orEmpty()
    }
  }

  companion object {
    private const val PLACES_FOR_GM = 5
    private const val MOST_WITNESSES = 200
    private const val NAMED_IN_CROWD = 3
    private val IN_SERIES = setOf(Highlight.TOWN_FOUNDED, Highlight.GUILD_FOUNDED, Highlight.STRONGHOLD_HELD)

    const val LAST_DAY = "THERE_ON_THE_LAST_DAY"
    private const val OLDEST_TOWN = "OLDEST_TOWN"
    private const val LONGEST_HELD_STRONGHOLD = "LONGEST_HELD_STRONGHOLD"

    private val CROWDS = listOf(
      Triple(Tally.PROFESSION, "RAREST_PROFESSION", "COMMONEST_PROFESSION"),
      Triple(Tally.SKILL, "RAREST_SKILL", "COMMONEST_SKILL"),
    )

    fun dayOf(absoluteDay: Long): GameDay {
      val ofYear = Math.floorMod(absoluteDay, BestiaDateTime.DAYS_PER_YEAR.toLong()).toInt()
      return GameDay(
        year = Math.floorDiv(absoluteDay, BestiaDateTime.DAYS_PER_YEAR.toLong()).toInt() + 1,
        month = ofYear / BestiaDateTime.DAYS_PER_MONTH + 1,
        day = ofYear % BestiaDateTime.DAYS_PER_MONTH + 1,
      )
    }
  }
}
