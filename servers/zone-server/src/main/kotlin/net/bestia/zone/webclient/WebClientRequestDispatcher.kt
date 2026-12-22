package net.bestia.zone.webclient

import net.bestia.bus.RequestHandler
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusRequest
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.webclient.query.BestiaQueries
import net.bestia.zone.webclient.query.BugReportSnapshots
import net.bestia.zone.webclient.query.CatalogQueries
import net.bestia.zone.webclient.query.ChatCommand
import net.bestia.zone.webclient.query.CompendiumQueries
import net.bestia.zone.webclient.query.GameLogQueries
import net.bestia.zone.webclient.query.GuildEmblemQueries
import net.bestia.zone.webclient.query.GuildQueries
import net.bestia.zone.webclient.query.InventoryQueries
import net.bestia.zone.webclient.query.JourneyCommand
import net.bestia.zone.webclient.query.CommissionCommands
import net.bestia.zone.webclient.query.LetterCommands
import net.bestia.zone.webclient.query.MapQueries
import net.bestia.zone.webclient.query.MasterQueries
import net.bestia.zone.webclient.query.PartyQueries
import net.bestia.zone.webclient.query.NotebookCommands
import net.bestia.zone.webclient.query.OrderPresetCommands
import net.bestia.zone.webclient.query.DiaryQueries
import net.bestia.zone.webclient.query.OrdersCommand
import net.bestia.zone.webclient.query.PlaceCommands
import net.bestia.zone.webclient.query.RecapQueries
import net.bestia.zone.webclient.query.WorkshopCommands
import net.bestia.zone.webclient.query.AuctionCommands
import net.bestia.zone.webclient.query.PostOfficeCommands
import net.bestia.zone.webclient.query.SurveyCommands
import net.bestia.zone.webclient.query.ChartCommands
import net.bestia.zone.webclient.query.TextQueries
import net.bestia.zone.webclient.query.TicketQueries
import net.bestia.zone.webclient.query.CovenantQueries
import net.bestia.zone.webclient.query.WorldQueries
import org.springframework.stereotype.Component

/** Routes each question from the api-server to the query that answers it. Runs on a bus worker thread. */
@Component
class WebClientRequestDispatcher(
  private val masters: MasterQueries,
  private val bestias: BestiaQueries,
  private val inventory: InventoryQueries,
  private val parties: PartyQueries,
  private val catalog: CatalogQueries,
  private val map: MapQueries,
  private val orders: OrdersCommand,
  private val presets: OrderPresetCommands,
  private val workshop: WorkshopCommands,
  private val diaries: DiaryQueries,
  private val places: PlaceCommands,
  private val tickets: TicketQueries,
  private val chat: ChatCommand,
  private val compendium: CompendiumQueries,
  private val emblems: GuildEmblemQueries,
  private val guilds: GuildQueries,
  private val journeys: JourneyCommand,
  private val notebook: NotebookCommands,
  private val letters: LetterCommands,
  private val commissions: CommissionCommands,
  private val postOffice: PostOfficeCommands,
  private val auctions: AuctionCommands,
  private val surveys: SurveyCommands,
  private val charts: ChartCommands,
  private val texts: TextQueries,
  private val bugReports: BugReportSnapshots,
  private val world: WorldQueries,
  private val covenant: CovenantQueries,
  private val recaps: RecapQueries,
  private val gameLog: GameLogQueries,
) : RequestHandler {

  override fun handle(request: BusRequest): BusReply {
    val id = request.correlationId
    val account = request.accountId

    return when (val query = request.query) {
      ZoneQuery.ListMasters -> BusReply.ok(id, masters.list(account))
      is ZoneQuery.MasterSheet -> found(id, masters.sheet(account, query.masterId))
      is ZoneQuery.BestiaRoster -> found(id, bestias.roster(account, query.masterId))
      is ZoneQuery.Inventory -> found(id, inventory.bag(account, query.masterId))
      is ZoneQuery.PartyRoster -> found(id, parties.party(account, query.masterId))
      is ZoneQuery.Compendium -> found(id, compendium.compendium(account, query.masterId))
      is ZoneQuery.GuildRoster -> found(id, guilds.guild(account, query.masterId))
      ZoneQuery.Catalog -> BusReply.ok(id, catalog.catalog())
      ZoneQuery.World -> BusReply.ok(id, world.world())
      ZoneQuery.Covenant -> BusReply.ok(id, covenant.covenant())
      ZoneQuery.MapMeta -> map.meta(id)
      is ZoneQuery.MapTile -> map.tile(id, account, query)
      is ZoneQuery.MapPlaces -> map.places(id, account, query)
      is ZoneQuery.MapServices -> map.services(id, account, query)
      ZoneQuery.MapMarkers -> map.markers(id)
      is ZoneQuery.MapCoverage -> map.coverage(id, account, query)
      is ZoneQuery.MapFind -> map.find(id, account, query)
      is ZoneQuery.MapPlace -> map.place(id, account, query)
      is ZoneQuery.HabitatTile -> map.habitat(id, account, query)
      is ZoneQuery.WhoseTicket -> tickets.owner(id, query)
      is ZoneQuery.BugReportSnapshot -> bugReports.snapshot(id, account)
      is ZoneQuery.GuildEmblem -> emblems.emblem(id, query)
      is ZoneQuery.Text -> texts.text(id, query)
      is ZoneQuery.SetOrders -> orders.apply(id, account, query)
      is ZoneQuery.OrderPresets -> presets.list(id, account, query)
      is ZoneQuery.SaveOrderPreset -> presets.save(id, account, query)
      is ZoneQuery.DeleteOrderPreset -> presets.delete(id, account, query)
      is ZoneQuery.Diary -> found(id, diaries.diary(account, query.masterId))
      is ZoneQuery.AwayReport -> found(id, diaries.awayReport(account, query.masterId))
      is ZoneQuery.BestiaPlaces -> places.list(id, account, query)
      is ZoneQuery.SaveAreaPlace -> places.saveArea(id, account, query)
      is ZoneQuery.SaveChestPlace -> places.saveChest(id, account, query)
      is ZoneQuery.DeletePlace -> places.delete(id, account, query)
      is ZoneQuery.Workshop -> workshop.list(id, account, query)
      is ZoneQuery.QueueAtStation -> workshop.queue(id, account, query)
      is ZoneQuery.CancelAtStation -> workshop.cancel(id, account, query)
      is ZoneQuery.MoveAtStation -> workshop.move(id, account, query)
      is ZoneQuery.SetStationWorker -> workshop.setWorker(id, account, query)
      is ZoneQuery.SendChat -> chat.send(id, account, query)
      is ZoneQuery.SendWhisper -> chat.whisper(id, account, query)
      is ZoneQuery.SendOnJourney -> journeys.send(id, account, query)
      is ZoneQuery.StopJourney -> journeys.stop(id, account, query)
      is ZoneQuery.NotebookList -> notebook.list(id, account, query)
      is ZoneQuery.NotebookPut -> notebook.put(id, account, query)
      is ZoneQuery.NotebookDelete -> notebook.delete(id, account, query)
      is ZoneQuery.Letters -> letters.list(id, account, query)
      is ZoneQuery.SendLetter -> letters.send(id, account, query)
      is ZoneQuery.ReadLetter -> letters.read(id, account, query)
      is ZoneQuery.DeleteLetter -> letters.delete(id, account, query)
      is ZoneQuery.Commissions -> commissions.list(id, account, query)
      is ZoneQuery.PostCommission -> commissions.post(id, account, query)
      is ZoneQuery.SignCommission -> commissions.sign(id, account, query)
      is ZoneQuery.WithdrawCommission -> commissions.withdraw(id, account, query)
      is ZoneQuery.AbandonCommission -> commissions.abandon(id, account, query)
      is ZoneQuery.Parcels -> postOffice.parcels(id, account, query)
      is ZoneQuery.CollectParcel -> postOffice.collect(id, account, query)
      is ZoneQuery.SendParcel -> postOffice.send(id, account, query)
      is ZoneQuery.AuctionHouse -> auctions.house(id, account, query)
      is ZoneQuery.AuctionAct -> auctions.act(id, account, query)
      is ZoneQuery.Theodolites -> surveys.list(id, account, query)
      is ZoneQuery.StartSurvey -> surveys.start(id, account, query)
      is ZoneQuery.SurveyStops -> surveys.stops(id, account, query)
      is ZoneQuery.MergeCharts -> charts.merge(id, account, query)
      is ZoneQuery.CopyChart -> charts.copy(id, account, query)
      is ZoneQuery.Recap -> found(id, recaps.recap(account, query.masterId))
      ZoneQuery.WorldRecords -> BusReply.ok(id, recaps.worldRecords())
      is ZoneQuery.GameLog -> found(id, gameLog.search(query))
    }
  }

  private fun found(correlationId: String, answer: ZoneAnswer?): BusReply {
    if (answer == null) {
      return BusReply.of(correlationId, BusReply.Status.NOT_FOUND)
    }
    return BusReply.ok(correlationId, answer)
  }
}
