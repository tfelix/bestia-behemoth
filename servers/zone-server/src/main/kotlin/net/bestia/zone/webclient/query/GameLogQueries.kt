package net.bestia.zone.webclient.query

import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.persistence.GameLogReader
import net.bestia.zone.gamelog.persistence.GameLogReader.EventRow
import net.bestia.zone.gamelog.persistence.GameLogReader.Search
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** The game log for a GM who follows up what became of a master's things. */
@Service
class GameLogQueries(
  private val reader: GameLogReader,
  private val masters: MasterRepository,
  private val items: ItemTemplateRegistry,
  private val bestias: BestiaCatalogue,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** Null when the master or item asked for does not exist, or nobody knows the kind. */
  fun search(query: ZoneQuery.GameLog): ZoneAnswer.GameLogPage? {
    val masterId = query.masterName?.let { idOfGone(it) ?: reader.masterIdOf(it) ?: return null }
    val itemId = query.item?.let { items.idOf(it) ?: return null }
    val kind = query.kind?.let { name -> GameEventKind.entries.firstOrNull { it.name == name } ?: return null }
    // Without one of these no index narrows the search, so it looks at the newest rows only.
    val isIndexed = masterId != null || itemId != null || query.itemInstanceId != null
    val from = query.fromEpochMs?.let(Instant::ofEpochMilli) ?: clock.instant().minus(UNINDEXED_REACH).takeUnless { isIndexed }

    val found = reader.search(
      Search(
        masterId, itemId, query.itemInstanceId, kind, from, query.toEpochMs?.let(Instant::ofEpochMilli),
        query.before?.let { Search.Position(Instant.ofEpochMilli(it.epochMs), it.id) },
      ),
      most = PAGE + 1,
    )

    return ZoneAnswer.GameLogPage(rowsOf(found.take(PAGE)), hasMore = found.size > PAGE)
  }

  private fun rowsOf(events: List<EventRow>): List<ZoneAnswer.GameLogPage.Row> {
    val involved = masters.findAllById(events.flatMap { listOfNotNull(it.masterId, it.otherMasterId) }.toSet())
      .associateBy { it.id }

    return events.map { event ->
      val master = event.masterId?.let(involved::get)
      ZoneAnswer.GameLogPage.Row(
        id = event.id,
        epochMs = event.happenedAt.toEpochMilli(),
        kind = event.kind,
        masterName = event.masterId?.let { master?.name ?: goneMaster(it) },
        accountId = master?.account?.id,
        otherMasterName = event.otherMasterId?.let { involved[it]?.name ?: goneMaster(it) },
        subject = if (event.kind in ABOUT_SPECIES) speciesOf(event.subject) else event.subject,
        item = event.itemId?.let { items.identifierOf(it) ?: "$it" },
        itemInstanceId = event.itemInstanceId,
        amount = event.amount,
        cause = event.cause,
        detail = event.detail,
        x = event.at?.x,
        y = event.at?.y,
        z = event.at?.z,
      )
    }
  }

  /** A GM must still tell two deleted masters apart, and can search for one by this name. */
  private fun goneMaster(masterId: Long): String {
    return "#$masterId"
  }

  private fun idOfGone(name: String): Long? {
    return if (name.startsWith("#")) name.drop(1).toLongOrNull() else null
  }

  private fun speciesOf(subject: String?): String? {
    return subject?.toLongOrNull()?.let(bestias::find)?.identifier ?: subject
  }

  private companion object {
    const val PAGE = 100
    val UNINDEXED_REACH: Duration = Duration.ofDays(1)

    val ABOUT_SPECIES = setOf(
      GameEventKind.KILL, GameEventKind.WORLD_BOSS_SLAIN, GameEventKind.DEATH, GameEventKind.CATCH,
      GameEventKind.WORLD_BOSS_CAUGHT, GameEventKind.BESTIA_HATCHED, GameEventKind.PERFECT_BESTIA, GameEventKind.BESTIA_LOST,
    ).map { it.name }
  }
}
