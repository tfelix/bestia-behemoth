package net.bestia.bus.contract

import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * What the api-server may ask a zone on behalf of an account. The account travels on the [BusRequest], never in
 * here, so a query cannot name somebody else's; every master id in a query is checked against it by the zone.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface ZoneQuery {

  data object ListMasters : ZoneQuery

  data class MasterSheet(val masterId: Long) : ZoneQuery

  data class BestiaRoster(val masterId: Long) : ZoneQuery

  data class Inventory(val masterId: Long) : ZoneQuery

  data class PartyRoster(val masterId: Long) : ZoneQuery

  /** The species [masterId] has seen, from its Bestia Compendium. */
  data class Compendium(val masterId: Long) : ZoneQuery

  data class GuildRoster(val masterId: Long) : ZoneQuery

  data object Catalog : ZoneQuery

  /** The world's name and age, and its doomsday as players know it. Answered with [ZoneAnswer.WorldData]. */
  data object World : ZoneQuery

  /** How the three Orders do in this Covenant week, public like the game's Covenant bars. [ZoneAnswer.CovenantData]. */
  data object Covenant : ZoneQuery

  data object MapMeta : ZoneQuery

  data class MapTile(val masterId: Long, val level: Int, val x: Long, val y: Long, val ifNoneMatch: String?) : ZoneQuery

  /** The places and services on [tiles], which are all of [level]. Answered with [ZoneAnswer.MapLayers]. */
  data class MapLayers(val masterId: Long, val level: Int, val tiles: List<TileAt>, val ifNoneMatch: String?) : ZoneQuery {
    data class TileAt(val x: Long, val y: Long)
  }

  /** The named regions [masterId] has charted some of. Answered with [ZoneAnswer.MapRegions]. */
  data class MapRegions(val masterId: Long, val ifNoneMatch: String?) : ZoneQuery

  /**
   * Every marker of the world map, of every master, for the api-server to keep and filter itself. Not checked
   * against the asker: only the api-server sends it, and it never hands a marker to anybody it is not for.
   * Answered with [ZoneAnswer.Markers].
   */
  data object MapMarkers : ZoneQuery

  /** Which blocks of the map [masterId] has charted, for fogging markers. Answered with [ZoneAnswer.ChartedBlocks]. */
  data class MapCoverage(val masterId: Long) : ZoneQuery

  /** One named place and its services, if the master charted it. Answered with [ZoneAnswer.PlaceDetail]. */
  data class MapPlace(val masterId: Long, val placeId: Long) : ZoneQuery

  /** The places the master has charted whose names contain [text]. Answered with [ZoneAnswer.Found]. */
  data class MapFind(val masterId: Long, val text: String) : ZoneQuery

  /** Where a species the master has seen lives, as an overlay for a map tile. Answered like [MapTile]. */
  data class HabitatTile(
    val masterId: Long,
    val speciesId: Long,
    val level: Int,
    val x: Long,
    val y: Long,
    val ifNoneMatch: String?,
  ) : ZoneQuery

  /**
   * Whose game connection holds [ticket], the HTTP ticket the zone hands its client at the socket handshake. The
   * one query sent before the asker is known: its request carries the account the ticket claims, see [HttpTicket],
   * only to reach the right node. The zone ignores it.
   */
  data class WhoseTicket(val ticket: String) : ZoneQuery

  /** The zone's own view of the asker's master and its surroundings, for a bug report. Answered with [ZoneAnswer.Snapshot]. */
  data object BugReportSnapshot : ZoneQuery

  /**
   * A guild emblem by the hash that names it. Not checked against the asker: an emblem shows on every member's
   * name tag, so whoever can see one may see the picture.
   */
  data class GuildEmblem(val hash: String) : ZoneQuery

  /**
   * The body of a text written for this world, in [locale] or else in English. Not checked against the asker: the
   * id is random and only handed to players the game showed the text to.
   */
  data class Text(val textId: String, val locale: String) : ZoneQuery

  /**
   * New orders for an owned bestia: a job and a courage step by name, a fallback job, the numbers set in Fine-tune and
   * the rules. With [presetId] it follows that preset instead, and [overrides] are only the numbers it keeps as its
   * own. A write: send it with an idempotency key.
   */
  data class SetOrders(
    val masterId: Long,
    val playerBestiaId: Long,
    val job: String,
    val courage: String,
    val fallbackJob: String? = null,
    val overrides: OrderNumbers = OrderNumbers(),
    val rules: List<OrderRuleLine> = emptyList(),
    val areaPlaceId: Long? = null,
    val chestPlaceId: Long? = null,
    val presetId: Long? = null,
    val careItems: OrderCareItems = OrderCareItems(),
    val gatherFilter: OrderGatherFilter = OrderGatherFilter(),
    val staysOutOfFights: Boolean = false,
    val route: OrderRoute = OrderRoute(),
  ) : ZoneQuery

  /** The master's order presets, by name. */
  data class OrderPresets(val masterId: Long) : ZoneQuery

  /**
   * Creates a preset, or with [presetId] changes one; every bestia that follows it gets the change. A write: send it
   * with an idempotency key.
   */
  data class SaveOrderPreset(val masterId: Long, val presetId: Long?, val name: String, val sheet: OrderSheet) : ZoneQuery

  /** Deletes a preset. Its bestias keep their orders, as their own. A write: send it with an idempotency key. */
  data class DeleteOrderPreset(val masterId: Long, val presetId: Long) : ZoneQuery

  /** The master's named places, and the chests they could name. */
  data class BestiaPlaces(val masterId: Long) : ZoneQuery

  /** Names a work area, or with [placeId] moves, resizes or renames one. A write: send it with an idempotency key. */
  data class SaveAreaPlace(
    val masterId: Long,
    val placeId: Long?,
    val name: String,
    val eastMetres: Double,
    val northMetres: Double,
    val radius: Long,
  ) : ZoneQuery

  /** Names one of the master's chests, or with [placeId] renames it. A write: send it with an idempotency key. */
  data class SaveChestPlace(val masterId: Long, val placeId: Long?, val name: String, val chestStructureId: Long) : ZoneQuery

  /**
   * Forgets a place. Orders that named it go back to home and the nearest chest. A write: send it with an idempotency
   * key.
   */
  data class DeletePlace(val masterId: Long, val placeId: Long) : ZoneQuery

  /** What the master's bestias did lately, newest first. */
  data class Diary(val masterId: Long) : ZoneQuery

  /** What each of the master's bestias did since the master last left the world. */
  data class AwayReport(val masterId: Long) : ZoneQuery

  /** The master's crafting stations, their queues and workers, and what the chest beside each can pay for. */
  data class Workshop(val masterId: Long) : ZoneQuery

  /** Queues [amount] of a recipe at a station, paid from the chest beside it. A write: send it with an idempotency key. */
  data class QueueAtStation(val masterId: Long, val structureId: Long, val recipeId: Long, val amount: Int) : ZoneQuery

  /**
   * Takes the queue entry at [index] off; its unused ingredients go into the chest beside the station as far as it
   * has room. A write: send it with an idempotency key.
   */
  data class CancelAtStation(val masterId: Long, val structureId: Long, val index: Int) : ZoneQuery

  /** Moves the queue entry at [from] to [to]. A write: send it with an idempotency key. */
  data class MoveAtStation(val masterId: Long, val structureId: Long, val from: Int, val to: Int) : ZoneQuery

  /**
   * Who works a station: the bestia [playerBestiaId], any free crafter, or with neither the master. A write: send it
   * with an idempotency key.
   */
  data class SetStationWorker(
    val masterId: Long,
    val structureId: Long,
    val playerBestiaId: Long?,
    val anyFreeCrafter: Boolean,
  ) : ZoneQuery

  /** A line of party or guild chat ([channel] PARTY or GUILD), said as [masterId]. A write: send it with an idempotency key. */
  data class SendChat(val masterId: Long, val channel: String, val text: String) : ZoneQuery

  /** A whisper from [masterId] to the master called [targetName]. A write: send it with an idempotency key. */
  data class SendWhisper(val masterId: Long, val targetName: String, val text: String) : ZoneQuery

  /**
   * Sends an owned bestia through [waypoints], or along the saved route under [routeKey] in the master's notebook -
   * from its last point back when [reverse]. A write: send it with an idempotency key.
   */
  data class SendOnJourney(
    val masterId: Long,
    val playerBestiaId: Long,
    val waypoints: List<MapPoint>,
    val routeKey: String? = null,
    val reverse: Boolean = false,
  ) : ZoneQuery

  /** Stops an owned bestia where it stands. A write: send it with an idempotency key. */
  data class StopJourney(val masterId: Long, val playerBestiaId: Long) : ZoneQuery

  /**
   * One collection of the player's notebook - routes, marks, map preferences - of [masterId], or of the whole
   * account when it is null. Answered with [ZoneAnswer.Notebook].
   */
  data class NotebookList(val masterId: Long?, val collection: String) : ZoneQuery

  /**
   * Keeps [json] under [key], or under a new key when it is null. With [baseRevision] it lands only while the entry
   * is still at it, 0 for one that must not exist yet. Answered with [ZoneAnswer.NotebookWritten]. A write.
   */
  data class NotebookPut(
    val masterId: Long?,
    val collection: String,
    val key: String?,
    val json: String,
    val baseRevision: Long?,
  ) : ZoneQuery

  /** Answered with [ZoneAnswer.NotebookWritten]. A write. */
  data class NotebookDelete(val masterId: Long?, val collection: String, val key: String, val baseRevision: Long?) : ZoneQuery

  /** [masterId]'s mailbox. Answered with [ZoneAnswer.Letters]. */
  data class Letters(val masterId: Long) : ZoneQuery

  /** A letter by pigeon from [masterId]. Answered with [ZoneAnswer.LetterSent]. A write: send it with an idempotency key. */
  data class SendLetter(val masterId: Long, val recipientName: String, val subject: String, val body: String) : ZoneQuery

  /** Answered with [ZoneAnswer.Done]. A write. */
  data class ReadLetter(val masterId: Long, val letterId: Long) : ZoneQuery

  /** Answered with [ZoneAnswer.Done]. A write. */
  data class DeleteLetter(val masterId: Long, val letterId: Long) : ZoneQuery

  /** The blackboard commissions [masterId] may see: open, signed and its own. Answered with [ZoneAnswer.Commissions]. */
  data class Commissions(val masterId: Long) : ZoneQuery

  /**
   * A commission posted from [masterId]'s home town, paid from its bag. [kind] is `GATHER`, `TRANSPORT` (goods packed
   * from the bag at the home-town board), `BOUNTY` (a species), `BOSS` (a lair), `OUTLAW` or `BODYGUARD`. Each kind
   * reads the fields its board form has. Answered with [ZoneAnswer.CommissionDone]. A write: send it with an
   * idempotency key.
   */
  data class PostCommission(
    val masterId: Long,
    val kind: String,
    val days: Int,
    val amount: Int = 1,
    val coinsEach: Long = 0,
    val reward: Long = 0,
    val itemId: Long? = null,
    val speciesId: Long? = null,
    val lairFeatureId: Long? = null,
    val targetName: String? = null,
    val destination: Int? = null,
    val jobMinutes: Int? = null,
    /** One of the master's bestias standing at a board: it posts there, in its own name. */
    val playerBestiaId: Long? = null,
  ) : ZoneQuery

  /** Answered with [ZoneAnswer.CommissionDone]. A write. With [playerBestiaId], that bestia signs at the board it stands at. */
  data class SignCommission(val masterId: Long, val questId: Long, val playerBestiaId: Long? = null) : ZoneQuery

  /** Answered with [ZoneAnswer.CommissionDone]. A write. */
  data class WithdrawCommission(val masterId: Long, val questId: Long) : ZoneQuery

  /** Answered with [ZoneAnswer.CommissionDone]. A write. */
  data class AbandonCommission(val masterId: Long, val questId: Long) : ZoneQuery

  /**
   * Every parcel to [masterId], on the road or waiting. With [playerBestiaId], as that bestia sees them at the post
   * office it stands at, and what its bag holds to send. Answered with [ZoneAnswer.Parcels].
   */
  data class Parcels(val masterId: Long, val playerBestiaId: Long? = null) : ZoneQuery

  /**
   * One page of the auction house the bestia [playerBestiaId] stands at; without it, only which bestias stand at
   * one. [item] narrows to one item identifier. Answered with [ZoneAnswer.AuctionHouse].
   */
  data class AuctionHouse(
    val masterId: Long,
    val playerBestiaId: Long? = null,
    val mine: Boolean = false,
    val page: Int = 0,
    val item: String? = null,
  ) : ZoneQuery

  /**
   * The bestia acts at the auction house it stands at, from its own bag. [action] is LIST, BUY, BID, CANCEL or TILL;
   * the other fields are what that action needs. Answered with [ZoneAnswer.AuctionDone]. A write.
   */
  data class AuctionAct(
    val masterId: Long,
    val playerBestiaId: Long,
    val action: String,
    val listingId: Long = 0,
    val playerItemId: Long = 0,
    val amount: Int = 0,
    val price: Long = 0,
    val days: Int = 0,
    val buyout: Long? = null,
  ) : ZoneQuery

  /** The bestia collects the lines [slotIds] of a parcel, all when empty. Answered with [ZoneAnswer.PostalDone]. A write. */
  data class CollectParcel(val masterId: Long, val playerBestiaId: Long, val parcelId: Long, val slotIds: List<Long>) : ZoneQuery

  /** The bestia sends goods from its bag, and gold, at the office it stands at. Answered with [ZoneAnswer.PostalDone]. A write. */
  data class SendParcel(
    val masterId: Long,
    val playerBestiaId: Long,
    val recipientName: String,
    val items: List<ParcelLine>,
    val gold: Long,
    val codPrice: Long,
    val coachOnly: Boolean,
  ) : ZoneQuery {
    /** [playerItemId] names a pile or copy in the bestia's bag, as [ZoneAnswer.Parcels.BagLine] shows it. */
    data class ParcelLine(val playerItemId: Long, val amount: Int)
  }

  /** [masterId]'s standing theodolites. Answered with [ZoneAnswer.Theodolites]. */
  data class Theodolites(val masterId: Long) : ZoneQuery

  /**
   * Pays for a survey of [km] at an idle theodolite of [masterId] and opens its needle game. Answered with
   * [ZoneAnswer.SurveyGame]. A write: send it with an idempotency key.
   */
  data class StartSurvey(val masterId: Long, val structureId: Long, val km: Int) : ZoneQuery

  /**
   * The stops for the game [StartSurvey] opened: milliseconds into each round. Answered with
   * [ZoneAnswer.SurveyOutcome]. A write: send it with an idempotency key.
   */
  data class SurveyStops(val masterId: Long, val structureId: Long, val stopsMs: List<Long>) : ZoneQuery

  /**
   * Joins two of [masterId]'s charts, by unique id, into a new one, using both up. Answered with [ZoneAnswer.Done].
   * A write: send it with an idempotency key.
   */
  data class MergeCharts(val masterId: Long, val firstUniqueId: Long, val secondUniqueId: Long) : ZoneQuery

  /**
   * Copies one of [masterId]'s charts onto empty paper; needs Copy Chart and spends paper and ink. Answered with
   * [ZoneAnswer.Done]. A write: send it with an idempotency key.
   */
  data class CopyChart(val masterId: Long, val uniqueId: Long) : ZoneQuery

  /** What is told of the world that ended last, and of [masterId] in it. Answered with [ZoneAnswer.Recap]. */
  data class Recap(val masterId: Long) : ZoneQuery

  /** Every number of the running world. For a GM: the api-server checks. Answered with [ZoneAnswer.WorldRecords]. */
  data object WorldRecords : ZoneQuery

  /**
   * The game log, newest first. For a GM: the api-server checks. Every field that is set narrows it; not found when
   * [masterName] or [item], an item identifier, names nothing. [before] is the last row of the page before.
   * Answered with [ZoneAnswer.GameLogPage].
   */
  data class GameLog(
    val masterName: String? = null,
    val item: String? = null,
    val itemInstanceId: Long? = null,
    val kind: String? = null,
    val fromEpochMs: Long? = null,
    val toEpochMs: Long? = null,
    val before: Row? = null,
  ) : ZoneQuery {
    data class Row(val epochMs: Long, val id: Long)
  }
}
