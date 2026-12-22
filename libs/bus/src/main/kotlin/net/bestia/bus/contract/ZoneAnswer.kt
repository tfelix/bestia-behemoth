package net.bestia.bus.contract

import com.fasterxml.jackson.annotation.JsonTypeInfo

/**
 * A zone's answer to one [ZoneQuery]. Positions are world metres on the map plane (east, north), already
 * converted from voxels, so no reader needs the world's voxel size to place a marker.
 *
 * `asOfEpochMs` is when the figure was true: now for something read from the live world, the last save for
 * something read from the database.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
sealed interface ZoneAnswer {

  data class Masters(val masters: List<Master>) : ZoneAnswer {
    data class Master(
      val id: Long,
      val slot: Int,
      val name: String,
      val level: Int,
      val home: String,
      val inWorld: Boolean,
    )
  }

  data class Sheet(
    val id: Long,
    val name: String,
    val level: Int,
    val exp: Int,
    val skillPoints: Int,
    val statusPoints: Int,
    val strength: Int,
    val vitality: Int,
    val intelligence: Int,
    val dexterity: Int,
    val willpower: Int,
    val agility: Int,
    val currentHealth: Int?,
    val home: String,
    val eastMetres: Double,
    val northMetres: Double,
    val inWorld: Boolean,
    val asOfEpochMs: Long,
    val skills: List<Skill>,
  ) : ZoneAnswer {
    /** A skill the master has learned, by its id in the skill catalog. */
    data class Skill(val id: Long, val level: Int)
  }

  data class Roster(val bestias: List<Bestia>) : ZoneAnswer {
    data class Bestia(
      val id: Long,
      val name: String?,
      val speciesId: Long,
      val species: String,
      val level: Int,
      val job: String,
      val courage: String,
      val inWorld: Boolean,
      val eastMetres: Double,
      val northMetres: Double,
      val asOfEpochMs: Long,
      /** How far it walks in a second, buffs included, so the app can tell how long a way takes. */
      val metresPerSecond: Double,
      /** Where it is travelling, null when it stands. */
      val journey: Journey? = null,
      val fallbackJob: String? = null,
      val overrides: OrderNumbers = OrderNumbers(),
      val rules: List<OrderRuleLine> = emptyList(),
      val areaPlaceId: Long? = null,
      val chestPlaceId: Long? = null,
      /** The preset it follows; null for orders of its own. */
      val presetId: Long? = null,
      /** The numbers it keeps as its own while it follows a preset. */
      val ownOverrides: OrderNumbers = OrderNumbers(),
      /** What it is doing now; null when it is not in the world. */
      val activity: Activity? = null,
      /** The jobs its species may take; the orders page greys out the rest. */
      val allowedJobs: List<String> = emptyList(),
      val careItems: OrderCareItems = OrderCareItems(),
      val gatherFilter: OrderGatherFilter = OrderGatherFilter(),
      val staysOutOfFights: Boolean = false,
      val route: OrderRoute = OrderRoute(),
    )

    /**
     * What a bestia is doing, for its status line. [kind] is CRAFTING, MINING, GATHERING, HAULING, BUILDING,
     * FETCHING_FOOD, EATING, HEALING, FIGHTING, RETREATING, SHELTERING, RESTING_AT_HOME, SLEEPING, GUARDING,
     * NOTHING_TO_GATHER, CONTROLLED (its player drives it) or IDLE. At a station, [item] is what it makes, [done] of
     * [total], at [station] (its kind); [pause] says why the station waits or the bestia stopped, if it did.
     */
    data class Activity(
      val kind: String,
      val item: String? = null,
      val done: Int? = null,
      val total: Int? = null,
      val station: String? = null,
      val pause: String? = null,
    )
  }

  /** [route] is the way still ahead as planned, coarsely; [waypoints] from [nextIndex] on are still to visit. */
  data class Journey(
    val name: String?,
    val waypoints: List<MapPoint>,
    val nextIndex: Int,
    val route: List<MapPoint>,
  ) : ZoneAnswer

  /** A notebook collection at [revision], its entries oldest first. [json] is each entry as the app shows it. */
  data class Notebook(val revision: Long, val entries: List<Entry>) : ZoneAnswer {
    data class Entry(val key: String, val revision: Long, val json: String)
  }

  /** A notebook write landed, and the collection is now at [revision]. [json] is null for a deletion. */
  data class NotebookWritten(val revision: Long, val key: String, val json: String?) : ZoneAnswer

  /** A write that has nothing to say back but that it was done. */
  data object Done : ZoneAnswer

  data class Bag(val holders: List<Holder>) : ZoneAnswer {
    data class Holder(
      val kind: String,
      val id: Long,
      val name: String?,
      val slots: List<Slot>,
    )

    data class Slot(
      val itemId: Long,
      val item: String,
      val amount: Int,
      val equippedIn: String?,
      val durability: Int,
      val maxDurability: Int,
      val upgradeLevel: Int,
      /** The copy's own id, for an item every copy of which is different, such as a chart; 0 for a pile. */
      val uniqueId: Long = 0,
    )
  }

  /** [party] is null when the master is in none. */
  data class PartyInfo(val party: Party?) : ZoneAnswer {
    data class Party(val name: String, val ownerMasterId: Long, val members: List<Member>)

    data class Member(val masterId: Long, val name: String, val level: Int, val online: Boolean)
  }

  data class GuildInfo(val guild: Guild?) : ZoneAnswer {
    /** [emblemHash] names the PNG at `/v1/web-client/emblems/{hash}.png`; empty while the guild has none. */
    data class Guild(
      val name: String,
      val level: Int,
      val motdTitle: String,
      val motdBody: String,
      val emblemHash: String,
      val members: List<Member>,
    )

    /** [lastAreaName] and [lastSeenEpochMillis] say where and when an offline member left the world. */
    data class Member(
      val masterId: Long,
      val name: String,
      val level: Int,
      val rankTitle: String,
      val isLeader: Boolean,
      val online: Boolean,
      val lastAreaName: String,
      val lastSeenEpochMillis: Long,
    )
  }

  /** Identifiers, not display names: names are translated by the reader, from the same tables as the client. */
  data class CatalogData(val version: String, val items: List<Item>, val bestias: List<Species>) : ZoneAnswer {
    data class Item(
      val id: Long,
      val identifier: String,
      val type: String,
      val weight: Int,
      val equipSlot: String?,
      val stackable: Boolean,
    )

    /**
     * [habitat] holds biome names, empty for any land. [inCompendium] is false for townsfolk and test creatures.
     * [size] is SMALL, MEDIUM or BIG; [weightKg] is the body weight with the size default already applied.
     * The comfort window is null for a species that bears the weather like a master. [weatherLikes] and
     * [weatherDislikes] hold weather kind names.
     */
    data class Species(
      val id: Long,
      val identifier: String,
      val kind: String,
      val element: String,
      val level: Int,
      val habitat: List<String>,
      val inCompendium: Boolean,
      val size: String,
      val weightKg: Int,
      val comfortMinCelsius: Double? = null,
      val comfortMaxCelsius: Double? = null,
      val weatherLikes: List<String> = emptyList(),
      val weatherDislikes: List<String> = emptyList(),
    )
  }

  /** Only the species the master has seen; the rest of the catalogue is unseen. */
  data class CompendiumData(val entries: List<Entry>) : ZoneAnswer {
    data class Entry(val speciesId: Long, val caught: Boolean, val firstSeenEpochMs: Long)
  }

  /**
   * [levels] are the zoom levels that have tiles, finest first; [minLevel] and [maxLevel] are its ends.
   * [metresPerVoxel] is for a reader that places entities by their voxel position, as the game client does.
   */
  data class MapInfo(
    val worldMapVersion: String,
    val tileSize: Int,
    val minLevel: Int,
    val maxLevel: Int,
    val levels: List<Int>,
    val worldWidthMetres: Double,
    val worldHeightMetres: Double,
    val metresPerVoxel: Double,
  ) : ZoneAnswer

  /** The PNG itself travels as the reply's body, not in the JSON. */
  data class Tile(val etag: String, val shared: Boolean) : ZoneAnswer

  /** A guild emblem's PNG, in the reply's body. Never changes under its [hash]. */
  data class Emblem(val hash: String) : ZoneAnswer

  /** A written text. [locale] is the language of [body]: English when the one asked for is not written yet. */
  data class Text(val textId: String, val locale: String, val body: String) : ZoneAnswer

  data class MapPlace(
    val id: Long,
    val kind: String,
    val x: Double,
    val y: Double,
    val name: String?,
    val tier: String?,
    val poi: String?,
  )

  /** A shop, inn, market or ward stone that stands now. [openFrom] and [openTo] are game hours, null for no hours. */
  data class MapService(
    val id: Long,
    val kind: String,
    val business: String?,
    val x: Double,
    val y: Double,
    val settlement: String?,
    val openFrom: Int?,
    val openTo: Int?,
  )

  /** In the order asked. */
  data class MapLayers(val etag: String, val tiles: List<TileLayers>) : ZoneAnswer {
    /** Not [charted]: nothing of the tile is. [shared]: all of it is, so its [places] never change in this world. */
    data class TileLayers(
      val x: Long,
      val y: Long,
      val charted: Boolean,
      val shared: Boolean,
      val places: List<MapPlace>,
      val services: List<MapService>,
    )
  }

  /**
   * [Region.x] and [Region.y] are a spot deep inside the part the asker has charted, [Region.spanMetres] the side of a
   * square of that part's area.
   */
  data class MapRegions(val etag: String, val regions: List<Region>) : ZoneAnswer {
    data class Region(
      val id: Int,
      val name: String,
      val x: Double,
      val y: Double,
      val water: Boolean,
      val spanMetres: Double,
    )
  }

  /** A place, the named region it lies in, and its standing services the asker has charted, by kind. */
  data class PlaceDetail(val place: MapPlace, val region: String?, val services: List<MapService>) : ZoneAnswer

  /** A name search's matches, best first. */
  data class Found(val places: List<MapPlace>) : ZoneAnswer

  /** Every marker of the world map at [revision]; see [ZoneEvent.MapMarkersChanged] for what follows it. */
  data class Markers(val revision: Long, val markers: List<MapMarker>) : ZoneAnswer

  /**
   * The square blocks of [blockMetres] in which a master has charted anything, as packed keys: block x in the high
   * 32 bits, block y in the low. Coarse on purpose: it is enough to keep a fogged marker off unknown land, and it
   * stays small enough to keep for every master who looks at the map.
   */
  data class ChartedBlocks(val blockMetres: Double, val blocks: Set<Long>) : ZoneAnswer {

    fun touches(bounds: MapBounds): Boolean {
      val west = Math.floorDiv(bounds.west.toLong(), blockMetres.toLong())
      val east = Math.floorDiv(bounds.east.toLong(), blockMetres.toLong())
      val south = Math.floorDiv(bounds.south.toLong(), blockMetres.toLong())
      val north = Math.floorDiv(bounds.north.toLong(), blockMetres.toLong())
      for (x in west..east) {
        for (y in south..north) {
          if (keyOf(x.toInt(), y.toInt()) in blocks) return true
        }
      }

      return false
    }

    companion object {
      fun keyOf(blockX: Int, blockY: Int): Long {
        return (blockX.toLong() shl 32) or (blockY.toLong() and 0xFFFF_FFFFL)
      }
    }
  }

  data class TicketOwner(val accountId: Long) : ZoneAnswer

  /** Already JSON: a dump of components whose shape the bus contract does not pin down. */
  data class Snapshot(val json: String) : ZoneAnswer

  /** The orders as stored. */
  data class Orders(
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
  ) : ZoneAnswer

  /** A master's named places, and every chest of theirs that a chest place can name. */
  data class BestiaPlaces(val places: List<BestiaPlace>, val chests: List<ChestSpot>) : ZoneAnswer {

    /** [kind] AREA or CHEST. [radius] in tiles, 0 for a chest; [chestStructureId] only for a chest. */
    data class BestiaPlace(
      val id: Long,
      val name: String,
      val kind: String,
      val eastMetres: Double,
      val northMetres: Double,
      val radius: Long,
      val chestStructureId: Long?,
    )

    data class ChestSpot(val structureId: Long, val eastMetres: Double, val northMetres: Double)
  }

  /** What a master's bestias did lately, newest first. */
  data class Diary(val lines: List<DiaryEntry>) : ZoneAnswer {

    /**
     * [kind] is NEW_ORDERS, HAULED, WORK_PAUSED, QUEUE_FINISHED, ATTACKED, RETREATED, DIED, LOST, OUT_OF_FOOD,
     * LOW_FOOD, EVENT_SENSED, FIELD_EMPTY, FALLBACK_STARTED, FOLLOW_NO_HOME or STATE. [items] are item identifiers with amounts,
     * [place] a station's kind or, for HAULED, the chest's name, [reason] why work stopped (a station pause,
     * CHEST_FULL, NO_CHEST or NO_ORE), for NEW_ORDERS and FALLBACK_STARTED the job, for EVENT_SENSED the kind of event, or for
     * STATE what the bestia does now (WORKING, IDLE, RESTING, PAUSED, FIGHTING, SHELTERING, TRAVELLING).
     */
    data class DiaryEntry(
      val playerBestiaId: Long,
      val atEpochMs: Long,
      val kind: String,
      val items: Map<String, Int>,
      val place: String?,
      val reason: String?,
    )
  }

  /**
   * What each of a master's bestias did since the master last left the world, as facts the app puts in words.
   * [masterInWorld] is true while the master plays: the game showed the report at login, so the app hides it.
   */
  data class AwayReport(val sinceEpochMs: Long, val masterInWorld: Boolean, val bestias: List<BestiaReport>) : ZoneAnswer {

    /**
     * [brought] are item identifiers with the amounts it hauled, [broughtTo] the named chests they went to and
     * [madeAt] the queues it finished per station kind. [timeIn] is seconds per state: WORKING, IDLE, RESTING,
     * PAUSED, FIGHTING, SHELTERING or TRAVELLING. [now] is an activity kind as in [Roster.Activity], NOT_IN_WORLD or
     * DEAD, [nowAt] its station. [blocker] is why it stopped, if it still has: CHEST_FULL, NO_CHEST, NO_ORE,
     * STATION_OUT, CANNOT_CRAFT, OUT_OF_FOOD or DIED; [hint] what gets it going again: EMPTY_CHEST, BUILD_CHEST,
     * BUILD_SHAFT, FEED_FIRE, ADD_INGREDIENTS, BRING_FOOD or REVIVE.
     */
    data class BestiaReport(
      val playerBestiaId: Long,
      val name: String?,
      val species: String,
      val brought: Map<String, Int>,
      val broughtTo: List<String>,
      val madeAt: Map<String, Int>,
      val timeIn: Map<String, Long>,
      val incidents: List<Incident>,
      val now: String,
      val nowAt: String?,
      val blocker: String?,
      val hint: String?,
    )

    /** One thing that happened, oldest first. [kind], [place] and [reason] are as in [Diary.DiaryEntry]. */
    data class Incident(val kind: String, val atEpochMs: Long, val reason: String?, val place: String?)
  }

  /**
   * A master's crafting stations, nearest the master's home first, and the devices they load and come back to later,
   * such as Mana Harvesters, with how far each has got.
   */
  data class Workshop(val stations: List<StationView>, val devices: List<DeviceProgress> = emptyList()) : ZoneAnswer {

    /**
     * A device as its window shows it. [inputs] and [output] name items by identifier. [jobStartedAtEpochMs] and
     * [jobReadyAtEpochMs] bracket what it works on now, both null while it works on nothing. [pause] says why it
     * stands still, if it does: OUTPUT_FULL, NO_INPUT, NO_MANA or NO_BESTIA_SLOT.
     */
    data class DeviceProgress(
      val id: Long,
      val kind: String,
      val eastMetres: Double,
      val northMetres: Double,
      val inputs: List<DeviceSlot>,
      val output: List<DeviceSlot>,
      val outputCapacity: Int,
      val jobStartedAtEpochMs: Long?,
      val jobReadyAtEpochMs: Long?,
      val pause: String?,
    )

    /** [item] is null for an empty input. [capacity] is 0 for an output stack, whose room is the output's. */
    data class DeviceSlot(val item: String?, val amount: Int, val capacity: Int)

    /**
     * [kind] as the structure names it. [worker] is OWNER, BESTIA ([workerBestiaId]) or ANY_FREE_CRAFTER. [pause] says
     * why the queue waits, if it does. [affordable] is what the chest beside it can pay for now; empty without one.
     */
    data class StationView(
      val id: Long,
      val kind: String,
      val eastMetres: Double,
      val northMetres: Double,
      val queue: List<QueueLine>,
      val worker: String,
      val workerBestiaId: Long?,
      val pause: String?,
      val hasChest: Boolean,
      val affordable: List<AffordableRecipe>,
    )

    /** [item] is the identifier of what the recipe makes; null for one that changes an item instead. */
    data class QueueLine(val recipeId: Long, val item: String?, val amount: Int, val done: Int)

    /** A recipe the chest can pay for [most] times. */
    data class AffordableRecipe(val recipeId: Long, val item: String, val most: Int)
  }

  /** A master's order presets, by name. [bestias] is how many follow each. */
  data class OrderPresets(val presets: List<Preset>) : ZoneAnswer {
    data class Preset(val id: Long, val name: String, val sheet: OrderSheet, val bestias: Int)
  }

  /**
   * Whether a chat line went out. [refusal] is null when it did, else why not: CHAT_LOCKED (Basic Skill below the
   * chat rank), NOT_IN_PARTY, NOT_IN_GUILD, or TARGET_UNAVAILABLE for a whisper to a name nobody has or to a player
   * neither in the game nor in an app. One answer for both, so whispers cannot tell who exists.
   */
  data class ChatSent(val refusal: String?) : ZoneAnswer {
    companion object {
      const val CHAT_LOCKED = "CHAT_LOCKED"
      const val NOT_IN_PARTY = "NOT_IN_PARTY"
      const val NOT_IN_GUILD = "NOT_IN_GUILD"
      const val TARGET_UNAVAILABLE = "TARGET_UNAVAILABLE"
    }
  }

  /** A mailbox, newest first. */
  data class Letters(val letters: List<Letter>) : ZoneAnswer {
    data class Letter(
      val letterId: Long,
      val senderName: String,
      val subject: String,
      val body: String,
      val sentAtEpochMs: Long,
      val expiresAtEpochMs: Long,
      val read: Boolean,
    )
  }

  /**
   * The commissions on the boards as one master sees them, the towns a Bodyguard may go to, and the master's bestias
   * that stand at a board now and can work there.
   */
  data class Commissions(
    val commissions: List<Commission>,
    val destinations: Map<Int, String>,
    val workers: List<Worker> = emptyList(),
  ) : ZoneAnswer {

    data class Worker(val playerBestiaId: Long, val name: String, val placeName: String)

    data class Commission(
      val questId: Long,
      /** `GATHER`, `TRANSPORT`, `BOUNTY` or `BODYGUARD`. */
      val kind: String,
      /** `OPEN`, `CLOSING`, `COMPLETED`, `EXPIRED`, `WITHDRAWN`, `SUPERSEDED` or `FAILED`. */
      val status: String,
      /** `ACCEPTED`, `POSTED` or `OFFERED`. */
      val role: String,
      val titleKey: String,
      /** The arguments of [titleKey]: an item as `item:<identifier>`, a species as `species:<identifier>`, else plain text. */
      val titleArgs: Map<String, String>,
      val suggestedLevel: Int,
      val deadlineEpochMs: Long,
      val posterName: String,
      val coinsEach: Long,
      val coins: Long,
      val exp: Long,
      val assigned: Boolean,
      val taken: Boolean,
      val stake: Long,
      val jobMinutes: Int,
      val progress: Int,
      val required: Int,
      /** The bestia that works it for this master; null when the master does. */
      val workerName: String? = null,
      val workerBestiaId: Long? = null,
      /** Where a Transport or a Bodyguard goes, on the map, for planning the way there; null for the other kinds. */
      val destinationName: String? = null,
      val destinationEastMetres: Double? = null,
      val destinationNorthMetres: Double? = null,
    )
  }

  /** [refusal] is the game's own code for why not, such as `BLACKBOARD_CANNOT_AFFORD`; null when it was done. */
  data class CommissionDone(val refusal: String?) : ZoneAnswer

  /**
   * Parcels to a master, soonest first. Collecting needs somebody at a post office: in the app, one of [workers].
   * With a bestia asked for, [officeName] is where it stands, [collectable] says what it may take there and [bag]
   * is what it can send.
   */
  data class Parcels(
    val parcels: List<Parcel>,
    val workers: List<Worker> = emptyList(),
    val officeName: String? = null,
    val bag: List<BagLine> = emptyList(),
  ) : ZoneAnswer {
    data class Parcel(
      val parcelId: Long,
      val senderName: String,
      val destinationName: String,
      val latestArrivalEpochMs: Long,
      val arrived: Boolean,
      val returning: Boolean,
      val goods: List<Goods>,
      val collectable: Boolean = false,
      /** Cash on delivery still to pay before the first item. */
      val codDue: Long = 0,
    )

    /** [item] is the item's identifier, as a bag slot names it; [slotId] names the line to collect alone. */
    data class Goods(val item: String, val amount: Int, val slotId: Long = 0)

    /** A bestia of the master that stands at a post office. */
    data class Worker(val playerBestiaId: Long, val name: String, val officeName: String)

    data class BagLine(val playerItemId: Long, val item: String, val amount: Int)
  }

  /** [refusal] is the game's reason by its OpError name, or null when it was done. */
  data class PostalDone(val refusal: String?) : ZoneAnswer

  /**
   * A page of the auction house a bestia stands at. [workers] are the master's bestias that stand at one; the rest
   * is empty until one of them is asked for. [till] is set when the master owns the house.
   */
  data class AuctionHouse(
    val workers: List<Worker>,
    val houseName: String? = null,
    val till: Long? = null,
    val page: Int = 0,
    val pageCount: Int = 0,
    val listings: List<Listing> = emptyList(),
    val bag: List<Parcels.BagLine> = emptyList(),
  ) : ZoneAnswer {
    data class Worker(val playerBestiaId: Long, val name: String, val houseName: String)

    /** [bid] is null for a fixed price. */
    data class Listing(
      val listingId: Long,
      val item: String,
      val amount: Int,
      val itemLevel: Int,
      val price: Long,
      val sellerName: String,
      val townName: String,
      val expiresAtEpochMs: Long,
      val bid: Bid?,
    )

    /** Zero is "none" for [current] and [buyout]; [leading] is the master's own bid. */
    data class Bid(val current: Long, val nextMin: Long, val buyout: Long, val leading: Boolean)
  }

  /** [refusal] is the game's reason by its OpError name, or null when it was done. */
  data class AuctionDone(val refusal: String?) : ZoneAnswer

  /** A master's theodolites. [radiusKm] is set while one surveys or its chart waits to be collected. */
  data class Theodolites(val theodolites: List<Theodolite>) : ZoneAnswer {
    /** [state] is IDLE, SURVEYING or READY; [remainingSeconds] is the work a SURVEYING one still needs. */
    data class Theodolite(
      val structureId: Long,
      val at: MapPoint,
      val state: String,
      val radiusKm: Int?,
      val remainingSeconds: Int?,
    ) {
      companion object {
        const val IDLE = "IDLE"
        const val SURVEYING = "SURVEYING"
        const val READY = "READY"
      }
    }
  }

  /**
   * A paid survey's needle game. In round i the needle points at `90 * sin(2 * PI * t / swingPeriodMs)` degrees
   * after t ms, and must stop within [arcWidthDegrees] around `arcCentresDegrees[i]`.
   */
  data class SurveyGame(
    val structureId: Long,
    val swingPeriodMs: Int,
    val arcWidthDegrees: Int,
    val arcCentresDegrees: List<Int>,
  ) : ZoneAnswer

  /** [outcome] is WON (the theodolite starts its work) or MISSED. */
  data class SurveyOutcome(val outcome: String) : ZoneAnswer

  /**
   * Whether a letter went out. [refusal] is null when it did, else why not: CHAT_LOCKED (Basic Skill below the chat
   * rank), RECIPIENT_UNKNOWN, RECIPIENT_FULL or CANNOT_AFFORD.
   */
  data class LetterSent(val refusal: String?) : ZoneAnswer {
    companion object {
      const val CHAT_LOCKED = "CHAT_LOCKED"
      const val RECIPIENT_UNKNOWN = "RECIPIENT_UNKNOWN"
      const val RECIPIENT_FULL = "RECIPIENT_FULL"
      const val CANNOT_AFFORD = "CANNOT_AFFORD"
    }
  }

  /**
   * [threat] is a `DoomKind` name and [stage] a `DoomStage` name. Both are null until the doomsday's onset: before it,
   * nothing in the world shows it.
   */
  data class WorldData(val name: String, val ageDays: Int, val threat: String?, val stage: String?) : ZoneAnswer

  /**
   * The running Covenant week. Orders are `Faction` names, results `CovenantResult` names. A quota of 0 means the
   * Foothold, which sets none. [circleOpposes] is null while the Circle opposes nobody.
   */
  data class CovenantData(
    val week: Int,
    val foothold: Boolean,
    val bars: List<CovenantBar>,
    val circleOpposes: String?,
    val ascendant: List<String>,
  ) : ZoneAnswer

  /** A day of the world's own calendar. All a recap says of when something happened. */
  data class GameDay(val year: Int, val month: Int, val day: Int)

  /**
   * One thing told of a world. [kind] is a `RecapRecord`, a `Highlight` or one of the few kinds `WorldRecap` adds, and
   * says what [amount] counts. A holder with an empty name is a master or guild that is gone.
   *
   * @property subject an item's or species' identifier, a skill id, or a name in capitals such as `BLACKSMITH`
   * @property name what the thing itself is called, such as a town
   * @property place counted from 1 where several compete, or where all of a kind are told of; 0 for a master's own number
   */
  data class Fact(
    val kind: String,
    val holders: List<String>,
    val subject: String? = null,
    val name: String? = null,
    val amount: Long? = null,
    val day: GameDay? = null,
    val place: Int = 1,
  )

  /** [worldName] is null, and the rest empty, until a world has ended. [own] is what the asking master did in it. */
  data class Recap(
    val worldName: String?,
    val lastDay: GameDay?,
    val saved: Boolean,
    val masterName: String,
    val world: List<Fact>,
    val own: List<Fact>,
  ) : ZoneAnswer

  data class WorldRecords(val worldName: String, val today: GameDay, val facts: List<Fact>) : ZoneAnswer

  data class GameLogPage(val rows: List<Row>, val hasMore: Boolean) : ZoneAnswer {
    /**
     * @property kind a `GameEventKind`
     * @property accountId of the master, for a GM who has to act on it
     * @property subject a species' identifier where the kind has one, else as it was logged
     * @property x in voxels, as the game's own GM commands take them
     */
    data class Row(
      val id: Long,
      val epochMs: Long,
      val kind: String,
      val masterName: String?,
      val accountId: Long?,
      val otherMasterName: String?,
      val subject: String?,
      val item: String?,
      val itemInstanceId: Long?,
      val amount: Long,
      val cause: String?,
      val detail: String?,
      val x: Long?,
      val y: Long?,
      val z: Long?,
    )
  }

  /** [lastWeek] is null before the Order's first scored week. */
  data class CovenantBar(val order: String, val score: Long, val quota: Long, val lastWeek: String?, val advantagePoints: Int)
}
