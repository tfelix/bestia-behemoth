package net.bestia.api.metrics

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.ZoneQuery
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.EnumMap
import java.util.concurrent.TimeUnit

/** [ZoneQuery]'s subtypes as a closed tag value: the `query` of `api.zone.ask`. Never anything that varies per request. */
enum class ZoneQueryKind {
  LIST_MASTERS,
  MASTER_SHEET,
  BESTIA_ROSTER,
  INVENTORY,
  PARTY_ROSTER,
  COMPENDIUM,
  GUILD_ROSTER,
  CATALOG,
  WORLD,
  COVENANT,
  MAP_META,
  MAP_TILE,
  MAP_PLACES,
  MAP_SERVICES,
  MAP_MARKERS,
  MAP_COVERAGE,
  MAP_FIND,
  MAP_PLACE,
  HABITAT_TILE,
  WHOSE_TICKET,
  BUG_REPORT_SNAPSHOT,
  GUILD_EMBLEM,
  TEXT,
  SET_ORDERS,
  ORDER_PRESETS,
  SAVE_ORDER_PRESET,
  DELETE_ORDER_PRESET,
  DIARY,
  AWAY_REPORT,
  BESTIA_PLACES,
  SAVE_AREA_PLACE,
  SAVE_CHEST_PLACE,
  DELETE_PLACE,
  WORKSHOP,
  QUEUE_AT_STATION,
  CANCEL_AT_STATION,
  MOVE_AT_STATION,
  SET_STATION_WORKER,
  SEND_CHAT,
  SEND_WHISPER,
  SEND_ON_JOURNEY,
  STOP_JOURNEY,
  NOTEBOOK_LIST,
  NOTEBOOK_PUT,
  NOTEBOOK_DELETE,
  LETTERS,
  SEND_LETTER,
  READ_LETTER,
  DELETE_LETTER,
  COMMISSIONS,
  POST_COMMISSION,
  SIGN_COMMISSION,
  WITHDRAW_COMMISSION,
  ABANDON_COMMISSION,
  PARCELS,
  COLLECT_PARCEL,
  SEND_PARCEL,
  AUCTION_HOUSE,
  AUCTION_ACT,
  THEODOLITES,
  START_SURVEY,
  SURVEY_STOPS,
  MERGE_CHARTS,
  COPY_CHART,
  RECAP,
  WORLD_RECORDS,
  GAME_LOG,
  ;

  companion object {
    fun of(query: ZoneQuery): ZoneQueryKind {
      return when (query) {
        is ZoneQuery.ListMasters -> LIST_MASTERS
        is ZoneQuery.MasterSheet -> MASTER_SHEET
        is ZoneQuery.BestiaRoster -> BESTIA_ROSTER
        is ZoneQuery.Inventory -> INVENTORY
        is ZoneQuery.PartyRoster -> PARTY_ROSTER
        is ZoneQuery.Compendium -> COMPENDIUM
        is ZoneQuery.GuildRoster -> GUILD_ROSTER
        is ZoneQuery.Catalog -> CATALOG
        is ZoneQuery.World -> WORLD
        is ZoneQuery.Covenant -> COVENANT
        is ZoneQuery.MapMeta -> MAP_META
        is ZoneQuery.MapTile -> MAP_TILE
        is ZoneQuery.MapPlaces -> MAP_PLACES
        is ZoneQuery.MapServices -> MAP_SERVICES
        is ZoneQuery.MapMarkers -> MAP_MARKERS
        is ZoneQuery.MapCoverage -> MAP_COVERAGE
        is ZoneQuery.MapFind -> MAP_FIND
        is ZoneQuery.MapPlace -> MAP_PLACE
        is ZoneQuery.HabitatTile -> HABITAT_TILE
        is ZoneQuery.WhoseTicket -> WHOSE_TICKET
        is ZoneQuery.BugReportSnapshot -> BUG_REPORT_SNAPSHOT
        is ZoneQuery.GuildEmblem -> GUILD_EMBLEM
        is ZoneQuery.Text -> TEXT
        is ZoneQuery.SetOrders -> SET_ORDERS
        is ZoneQuery.OrderPresets -> ORDER_PRESETS
        is ZoneQuery.SaveOrderPreset -> SAVE_ORDER_PRESET
        is ZoneQuery.DeleteOrderPreset -> DELETE_ORDER_PRESET
        is ZoneQuery.Diary -> DIARY
        is ZoneQuery.AwayReport -> AWAY_REPORT
        is ZoneQuery.BestiaPlaces -> BESTIA_PLACES
        is ZoneQuery.SaveAreaPlace -> SAVE_AREA_PLACE
        is ZoneQuery.SaveChestPlace -> SAVE_CHEST_PLACE
        is ZoneQuery.DeletePlace -> DELETE_PLACE
        is ZoneQuery.Workshop -> WORKSHOP
        is ZoneQuery.QueueAtStation -> QUEUE_AT_STATION
        is ZoneQuery.CancelAtStation -> CANCEL_AT_STATION
        is ZoneQuery.MoveAtStation -> MOVE_AT_STATION
        is ZoneQuery.SetStationWorker -> SET_STATION_WORKER
        is ZoneQuery.SendChat -> SEND_CHAT
        is ZoneQuery.SendWhisper -> SEND_WHISPER
        is ZoneQuery.SendOnJourney -> SEND_ON_JOURNEY
        is ZoneQuery.StopJourney -> STOP_JOURNEY
        is ZoneQuery.NotebookList -> NOTEBOOK_LIST
        is ZoneQuery.NotebookPut -> NOTEBOOK_PUT
        is ZoneQuery.NotebookDelete -> NOTEBOOK_DELETE
        is ZoneQuery.Letters -> LETTERS
        is ZoneQuery.SendLetter -> SEND_LETTER
        is ZoneQuery.ReadLetter -> READ_LETTER
        is ZoneQuery.DeleteLetter -> DELETE_LETTER
        is ZoneQuery.Commissions -> COMMISSIONS
        is ZoneQuery.PostCommission -> POST_COMMISSION
        is ZoneQuery.SignCommission -> SIGN_COMMISSION
        is ZoneQuery.WithdrawCommission -> WITHDRAW_COMMISSION
        is ZoneQuery.AbandonCommission -> ABANDON_COMMISSION
        is ZoneQuery.Parcels -> PARCELS
        is ZoneQuery.CollectParcel -> COLLECT_PARCEL
        is ZoneQuery.SendParcel -> SEND_PARCEL
        is ZoneQuery.AuctionHouse -> AUCTION_HOUSE
        is ZoneQuery.AuctionAct -> AUCTION_ACT
        is ZoneQuery.Theodolites -> THEODOLITES
        is ZoneQuery.StartSurvey -> START_SURVEY
        is ZoneQuery.SurveyStops -> SURVEY_STOPS
        is ZoneQuery.MergeCharts -> MERGE_CHARTS
        is ZoneQuery.CopyChart -> COPY_CHART
        is ZoneQuery.Recap -> RECAP
        is ZoneQuery.WorldRecords -> WORLD_RECORDS
        is ZoneQuery.GameLog -> GAME_LOG
      }
    }
  }
}

/** How an ask ended: a reply of some status, or none at all. */
enum class AskResult {
  OK,
  NOT_MODIFIED,
  NOT_FOUND,
  INVALID,
  BUSY,
  TIMEOUT,
  UNAVAILABLE,
  ERROR,
  ;

  companion object {
    fun of(status: BusReply.Status): AskResult {
      return when (status) {
        BusReply.Status.OK -> OK
        BusReply.Status.NOT_MODIFIED -> NOT_MODIFIED
        BusReply.Status.NOT_FOUND -> NOT_FOUND
        BusReply.Status.INVALID -> INVALID
        BusReply.Status.BUSY -> BUSY
      }
    }
  }
}

/**
 * `api.zone.ask`, how long the zone took to answer and how each ask ended, by query type. Every combination is
 * registered at start, so a series that has not happened yet reads zero rather than missing.
 */
@Component
class ZoneAskMetrics(registry: MeterRegistry) {

  private val timers = EnumMap<ZoneQueryKind, EnumMap<AskResult, Timer>>(ZoneQueryKind::class.java)

  init {
    for (kind in ZoneQueryKind.entries) {
      val byResult = EnumMap<AskResult, Timer>(AskResult::class.java)
      for (result in AskResult.entries) {
        byResult[result] = Timer.builder("api.zone.ask")
          .description("Time from sending a request to the zone until its reply, or the failure that ended the wait")
          .tag("query", kind.name.lowercase())
          .tag("result", result.name.lowercase())
          .serviceLevelObjectives(*SLOS)
          .register(registry)
      }
      timers[kind] = byResult
    }
  }

  fun record(query: ZoneQuery, result: AskResult, startedNanos: Long) {
    timers.getValue(ZoneQueryKind.of(query)).getValue(result).record(System.nanoTime() - startedNanos, TimeUnit.NANOSECONDS)
  }

  private companion object {
    val SLOS = arrayOf(10, 50, 100, 250, 500, 1_000, 2_500, 5_000).map { Duration.ofMillis(it.toLong()) }.toTypedArray()
  }
}
