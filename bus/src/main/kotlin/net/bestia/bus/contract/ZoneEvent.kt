package net.bestia.bus.contract

import com.fasterxml.jackson.annotation.JsonTypeInfo

/** Something that happened in a zone that an account's companion app should hear about. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface ZoneEvent {
  val accountId: Long

  companion object {
    /** The [accountId] of an event that concerns every account, such as a public map marker. */
    const val EVERYBODY = 0L
  }

  /** The master's home town fell, and the master now lives in [newHome]. */
  data class HomeFell(
    override val accountId: Long,
    val masterId: Long,
    val masterName: String,
    val fallen: String,
    val newHome: String,
  ) : ZoneEvent

  /** An owned bestia died while nobody was playing its master. It stays down until the master comes back, unless [lostForGood]. */
  data class BestiaDiedAway(
    override val accountId: Long,
    val masterId: Long,
    val playerBestiaId: Long,
    val bestiaName: String?,
    val species: String,
    val lostForGood: Boolean = false,
  ) : ZoneEvent

  data class ConstructionDone(override val accountId: Long, val masterId: Long, val kind: String) : ZoneEvent

  data class OrdersChanged(
    override val accountId: Long,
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
    val ownOverrides: OrderNumbers = OrderNumbers(),
    val careItems: OrderCareItems = OrderCareItems(),
    val gatherFilter: OrderGatherFilter = OrderGatherFilter(),
    val staysOutOfFights: Boolean = false,
    val route: OrderRoute = OrderRoute(),
  ) : ZoneEvent

  /**
   * Something an owned bestia did, as its diary says it: [kind] NEW_ORDERS, HAULED, WORK_PAUSED, QUEUE_FINISHED,
   * ATTACKED, RETREATED, OUT_OF_FOOD, LOW_FOOD or EVENT_SENSED, with [place] and [reason] as the diary has them. [whilePlaying] when the player was in the
   * game to see it, which is no time to wake them.
   */
  data class BestiaHappening(
    override val accountId: Long,
    val masterId: Long,
    val playerBestiaId: Long,
    val bestiaName: String?,
    val species: String,
    val kind: String,
    val place: String?,
    val reason: String?,
    val whilePlaying: Boolean,
    /** Item identifiers with amounts, for a haul. */
    val items: Map<String, Int> = emptyMap(),
  ) : ZoneEvent

  /** The account entered the world with [masterId], or left it ([inWorld] false, [masterId] null). */
  data class Presence(override val accountId: Long, val masterId: Long?, val inWorld: Boolean) : ZoneEvent

  /** [masterId] saw or caught a species for the first time. */
  data class CompendiumChanged(override val accountId: Long, val masterId: Long) : ZoneEvent

  /**
   * Markers of the world map changed, and the zone's marker set is now at [revision]. For everybody when
   * [accountId] is [EVERYBODY], else for that account's master alone. A revision more than one past the last one an
   * api-server applied means it missed one, and it asks for all markers again.
   */
  data class MapMarkersChanged(
    override val accountId: Long,
    val revision: Long,
    val upserts: List<MapMarker>,
    val removedIds: List<String>,
  ) : ZoneEvent

  /** What [masterId] can see of the map may have changed. */
  data class ChartsChanged(override val accountId: Long, val masterId: Long) : ZoneEvent

  /**
   * A notebook entry was written or [deleted], in either app, and its [collection] - of [masterId], or of the whole
   * account when null - is now at [revision]. [json] is the entry as shown, null for a deletion. A revision more than
   * one past the last one an app saw means it missed one, and lists the collection again.
   */
  data class NotebookChanged(
    override val accountId: Long,
    val masterId: Long?,
    val collection: String,
    val key: String,
    val revision: Long,
    val deleted: Boolean,
    val json: String?,
  ) : ZoneEvent

  /**
   * A line of chat that reached [masterId], typed in the game or in an app. Party and guild lines ([channel] PARTY or
   * GUILD) come once per member, the sender's own master included. A whisper ([channel] WHISPER) comes to its target
   * and to its writer; the writer's copy names the master it went to in [targetName].
   */
  data class ChatLine(
    override val accountId: Long,
    val masterId: Long,
    val channel: String,
    val senderName: String,
    val text: String,
    val sentAtEpochMs: Long,
    val targetName: String? = null,
  ) : ZoneEvent

  /**
   * An owned bestia's journey ended, where it stands now. [failure] is null when it arrived, else NO_ROUTE, STUCK
   * or DIED. [whilePlaying] is true when the player was in the game and was told there.
   */
  data class JourneyEnded(
    override val accountId: Long,
    val masterId: Long,
    val playerBestiaId: Long,
    val bestiaName: String?,
    val species: String,
    val journeyName: String?,
    val failure: String?,
    val position: MapPoint,
    val whilePlaying: Boolean,
  ) : ZoneEvent

  /** A pigeon brought a letter to [masterId]. */
  data class LetterArrived(
    override val accountId: Long,
    val masterId: Long,
    val letterId: Long,
    val senderName: String,
    val subject: String,
  ) : ZoneEvent

  /** A parcel to [masterId] waits at [officeName]. */
  data class ParcelArrived(
    override val accountId: Long,
    val masterId: Long,
    val parcelId: Long,
    val senderName: String,
    val officeName: String,
  ) : ZoneEvent
}
