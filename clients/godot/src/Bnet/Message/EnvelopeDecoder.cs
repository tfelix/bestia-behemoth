using System;
using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Protocol;

namespace BestiaBehemothClient.Bnet.Message
{
  /// <summary>
  /// Turns a received envelope into the message object the game listens for. Every case the server sends has
  /// an entry here, or is listed in <see cref="EnvelopeCases.NotUsedYet"/>; <c>EnvelopeDecoderTest</c> checks it.
  /// </summary>
  public static class EnvelopeDecoder
  {
    private static readonly Dictionary<Envelope.MessageOneofCase, Func<Envelope, ISMSG>> Routes = new()
    {
      [Envelope.MessageOneofCase.AuthenticationSuccess] = e => AuthenticationSuccess.FromProto(e.AuthenticationSuccess),
      [Envelope.MessageOneofCase.Pong] = _ => new Pong(),
      [Envelope.MessageOneofCase.Master] = e => Master.MasterSMSG.FromProto(e.Master),
      [Envelope.MessageOneofCase.DamageEntity] = e => Entity.DamageEntitySMSG.FromProto(e.DamageEntity),
      [Envelope.MessageOneofCase.SkillFx] = e => Entity.SkillFxSMSG.FromProto(e.SkillFx),
      [Envelope.MessageOneofCase.Self] = e => Master.SelfSMSG.FromProto(e.Self),
      [Envelope.MessageOneofCase.OwnedBestias] = e => Master.OwnedBestiasSMSG.FromProto(e.OwnedBestias),
      [Envelope.MessageOneofCase.BestiaActivity] = e => Master.BestiaActivitySMSG.FromProto(e.BestiaActivity),
      [Envelope.MessageOneofCase.BestiaNews] = e => Master.BestiaNewsSMSG.FromProto(e.BestiaNews),
      [Envelope.MessageOneofCase.AwayReport] = e => Master.AwayReportSMSG.FromProto(e.AwayReport),
      [Envelope.MessageOneofCase.BestiaDiary] = e => Master.BestiaDiarySMSG.FromProto(e.BestiaDiary),
      [Envelope.MessageOneofCase.ActiveEntity] = e => Master.ActiveEntitySMSG.FromProto(e.ActiveEntity),
      [Envelope.MessageOneofCase.SkillCooldown] = e => Entity.SkillCooldownSMSG.FromProto(e.SkillCooldown),
      [Envelope.MessageOneofCase.JourneyEnded] = e => Entity.JourneyEndedSMSG.FromProto(e.JourneyEnded),
      [Envelope.MessageOneofCase.Notebook] = e => Notebook.NotebookSMSG.FromProto(e.Notebook),
      [Envelope.MessageOneofCase.NotebookChanged] = e => Notebook.NotebookChangedSMSG.FromProto(e.NotebookChanged),
      [Envelope.MessageOneofCase.BestiaCapture] = e => Master.BestiaCaptureSMSG.FromProto(e.BestiaCapture),
      [Envelope.MessageOneofCase.OperationSuccess] = e => OperationSuccess.FromProto(e.OperationSuccess),
      [Envelope.MessageOneofCase.OperationError] = e => OperationError.FromProto(e.OperationError),
      [Envelope.MessageOneofCase.ChatSmsg] = e => System.ChatSMSG.FromProto(e.ChatSmsg),
      [Envelope.MessageOneofCase.Dialog] = e => System.DialogSMSG.FromProto(e.Dialog),
      [Envelope.MessageOneofCase.Conversation] = e => System.ConversationSMSG.FromProto(e.Conversation),
      [Envelope.MessageOneofCase.Readable] = e => System.ReadableSMSG.FromProto(e.Readable),
      [Envelope.MessageOneofCase.Announcement] = e => System.AnnouncementSMSG.FromProto(e.Announcement),
      [Envelope.MessageOneofCase.WorldEnd] = e => System.WorldEndSMSG.FromProto(e.WorldEnd),
      [Envelope.MessageOneofCase.WorldHold] = e => System.WorldHoldSMSG.FromProto(e.WorldHold),
      [Envelope.MessageOneofCase.CraftableRecipes] = e => Crafting.CraftableRecipesSMSG.FromProto(e.CraftableRecipes),
      [Envelope.MessageOneofCase.DiscoveryResult] = e => Crafting.DiscoveryResultSMSG.FromProto(e.DiscoveryResult),
      [Envelope.MessageOneofCase.MaterialAxes] = e => Crafting.MaterialAxesSMSG.FromProto(e.MaterialAxes),
      [Envelope.MessageOneofCase.StationState] = e => Crafting.StationStateSMSG.FromProto(e.StationState),
      [Envelope.MessageOneofCase.DeviceState] = e => Device.DeviceStateSMSG.FromProto(e.DeviceState),
      [Envelope.MessageOneofCase.MiningShaft] = e => Crafting.MiningShaftSMSG.FromProto(e.MiningShaft),
      [Envelope.MessageOneofCase.StorageOpened] = e => Inventory.StorageOpenedSMSG.FromProto(e.StorageOpened),
      [Envelope.MessageOneofCase.BreedingFarm] = e => Breeding.BreedingFarmSMSG.FromProto(e.BreedingFarm),
      [Envelope.MessageOneofCase.BestiaAiConfig] = e => Master.BestiaAiConfigSMSG.FromProto(e.BestiaAiConfig),
      [Envelope.MessageOneofCase.OrderBook] = e => Master.OrderBookSMSG.FromProto(e.OrderBook),
      [Envelope.MessageOneofCase.BestiaEgg] = e => Breeding.BestiaEggSMSG.FromProto(e.BestiaEgg),
      [Envelope.MessageOneofCase.WorldInfo] = e => Map.WorldInfoSMSG.FromProto(e.WorldInfo),
      [Envelope.MessageOneofCase.WorldTime] = e => Map.WorldTimeSMSG.FromProto(e.WorldTime),
      [Envelope.MessageOneofCase.ChunkManifest] = e => Map.ChunkManifestSMSG.FromProto(e.ChunkManifest),
      // Converted but not decoded. Decoding here would put a whole login's worth of chunks into the one
      // frame that drains the queue; ChunkStreamManager spreads it instead.
      [Envelope.MessageOneofCase.ChunkData] = e => Map.ChunkDataSMSG.FromProto(e.ChunkData),
      [Envelope.MessageOneofCase.ChunkPatch] = e => Map.ChunkPatchSMSG.FromProto(e.ChunkPatch),
      [Envelope.MessageOneofCase.Weather] = e => Map.WeatherSMSG.FromProto(e.Weather),
      // A MapSMSG rather than an EntitySMSG, so EntityManager never sees it.
      // See ChunkStaticEntitiesSMSG: routing these through the entity path would instantiate a full
      // Entity.tscn per tree.
      [Envelope.MessageOneofCase.ChunkStaticEntities] =
        e => Map.ChunkStaticEntitiesSMSG.FromProto(e.ChunkStaticEntities),
      // A MapSMSG for ChunkStaticEntitiesSMSG's reason: it describes ground, not an entity this client ever
      // spawned, so EntityManager must never see it.
      [Envelope.MessageOneofCase.ChunkGroundOverlay] =
        e => Map.ChunkGroundOverlaySMSG.FromProto(e.ChunkGroundOverlay, WorldLayout.ChunkSize),
      // Also a MapSMSG: lasting marks on the ground, not an entity.
      [Envelope.MessageOneofCase.ChunkGroundLayers] =
        e => Map.ChunkGroundLayersSMSG.FromProto(e.ChunkGroundLayers, WorldLayout.ChunkSize),
      // Also a MapSMSG: what walked over the ground, not an entity.
      [Envelope.MessageOneofCase.ChunkGroundStamps] = e => Map.ChunkGroundStampsSMSG.FromProto(e.ChunkGroundStamps),
      // Also a MapSMSG: the numbers those marks are laid by, which describe the world rather than an entity.
      [Envelope.MessageOneofCase.GroundMarkRules] = e => Map.GroundMarkRulesSMSG.FromProto(e.GroundMarkRules),
      // Also a MapSMSG, and for the same reason: it names a prop, not an entity the client ever spawned.
      [Envelope.MessageOneofCase.StaticEntityRemoved] =
        e => Map.StaticEntityRemovedSMSG.FromProto(e.StaticEntityRemoved),
      // Building pieces are chunk data on the server, never entities.
      [Envelope.MessageOneofCase.ChunkStructures] = e => Map.ChunkStructuresSMSG.FromProto(e.ChunkStructures),
      [Envelope.MessageOneofCase.StructureDelta] = e => Map.StructureDeltaSMSG.FromProto(e.StructureDelta),
      [Envelope.MessageOneofCase.TreasureShimmer] = e => Map.TreasureShimmerSMSG.FromProto(e.TreasureShimmer),
      [Envelope.MessageOneofCase.GmManaLayer] = e => Map.GmManaLayerSMSG.FromProto(e.GmManaLayer),
      [Envelope.MessageOneofCase.MapMarkersChanged] = e => Map.MapMarkersChangedSMSG.FromProto(e.MapMarkersChanged),
      [Envelope.MessageOneofCase.FactionStanding] = e => Faction.FactionStandingSMSG.FromProto(e.FactionStanding),
      [Envelope.MessageOneofCase.TemplePriest] = e => Faction.TemplePriestSMSG.FromProto(e.TemplePriest),
      [Envelope.MessageOneofCase.AtonementOffer] = e => Faction.AtonementOfferSMSG.FromProto(e.AtonementOffer),
      [Envelope.MessageOneofCase.TradeRequest] = e => Trade.TradeRequestSMSG.FromProto(e.TradeRequest),
      [Envelope.MessageOneofCase.TradeState] = e => Trade.TradeStateSMSG.FromProto(e.TradeState),
      [Envelope.MessageOneofCase.ShopOffer] = e => Shop.ShopOfferSMSG.FromProto(e.ShopOffer),
      [Envelope.MessageOneofCase.ShopQuoteResult] = e => Shop.ShopQuoteSMSG.FromProto(e.ShopQuoteResult),
      [Envelope.MessageOneofCase.AuctionHouseOpen] = e => Auction.AuctionHouseOpenSMSG.FromProto(e.AuctionHouseOpen),
      [Envelope.MessageOneofCase.SurveyMinigame] = e => Survey.SurveyMinigameSMSG.FromProto(e.SurveyMinigame),
      [Envelope.MessageOneofCase.SenseMarks] = e => Sense.SenseMarksSMSG.FromProto(e.SenseMarks),
      [Envelope.MessageOneofCase.ScrySight] = e => Scry.ScrySightSMSG.FromProto(e.ScrySight),
      [Envelope.MessageOneofCase.MonsterSense] = e => Sense.MonsterSenseSMSG.FromProto(e.MonsterSense),
      [Envelope.MessageOneofCase.AuctionListings] = e => Auction.AuctionListingsSMSG.FromProto(e.AuctionListings),
      [Envelope.MessageOneofCase.AuctionPurchased] = e => Auction.AuctionPurchasedSMSG.FromProto(e.AuctionPurchased),
      [Envelope.MessageOneofCase.StreetStall] = e => Stall.StreetStallSMSG.FromProto(e.StreetStall),
      [Envelope.MessageOneofCase.TradeAgreementOffer] = e => Auction.TradeAgreementOfferSMSG.FromProto(e.TradeAgreementOffer),
      [Envelope.MessageOneofCase.TradeLinkNotice] = e => Auction.TradeLinkNoticeSMSG.FromProto(e.TradeLinkNotice),
      [Envelope.MessageOneofCase.Pickups] = e => Auction.PickupsSMSG.FromProto(e.Pickups),
      [Envelope.MessageOneofCase.SettlementPlanned] = e => Settlement.SettlementPlannedSMSG.FromProto(e.SettlementPlanned),
      [Envelope.MessageOneofCase.SettlementSign] = e => Settlement.SettlementSignSMSG.FromProto(e.SettlementSign),
      [Envelope.MessageOneofCase.SettlementOffer] = e => Settlement.SettlementOfferSMSG.FromProto(e.SettlementOffer),
      [Envelope.MessageOneofCase.SettlementNotice] = e => Settlement.SettlementNoticeSMSG.FromProto(e.SettlementNotice),
      [Envelope.MessageOneofCase.TownWorks] = e => Settlement.TownWorksSMSG.FromProto(e.TownWorks),
      [Envelope.MessageOneofCase.EmpyritePlantOffer] =
        e => Stronghold.EmpyritePlantOfferSMSG.FromProto(e.EmpyritePlantOffer),
      [Envelope.MessageOneofCase.Stronghold] = e => Stronghold.StrongholdSMSG.FromProto(e.Stronghold),
      [Envelope.MessageOneofCase.StrongholdTab] = e => Stronghold.StrongholdTabSMSG.FromProto(e.StrongholdTab),
      [Envelope.MessageOneofCase.SpellScrolls] = e => SpellScroll.SpellScrollsSMSG.FromProto(e.SpellScrolls),
      [Envelope.MessageOneofCase.InscriptionOptions] =
        e => SpellScroll.InscriptionOptionsSMSG.FromProto(e.InscriptionOptions),
      [Envelope.MessageOneofCase.SpellBindings] = e => SpellBinding.SpellBindingsSMSG.FromProto(e.SpellBindings),
      [Envelope.MessageOneofCase.Letters] = e => Postal.LettersSMSG.FromProto(e.Letters),
      [Envelope.MessageOneofCase.QuestLog] = e => Quest.QuestLogSMSG.FromProto(e.QuestLog),
      [Envelope.MessageOneofCase.QuestUpdated] = e => Quest.QuestUpdatedSMSG.FromProto(e.QuestUpdated),
      [Envelope.MessageOneofCase.Blackboard] = e => Quest.BlackboardSMSG.FromProto(e.Blackboard),
      [Envelope.MessageOneofCase.LetterArrived] = e => Postal.LetterArrivedSMSG.FromProto(e.LetterArrived),
      [Envelope.MessageOneofCase.LetterSent] = e => Postal.LetterSentSMSG.FromProto(e.LetterSent),
      [Envelope.MessageOneofCase.PostOfficeOpen] = e => Postal.PostOfficeOpenSMSG.FromProto(e.PostOfficeOpen),
      [Envelope.MessageOneofCase.Parcels] = e => Postal.ParcelsSMSG.FromProto(e.Parcels),
      [Envelope.MessageOneofCase.ParcelQuote] = e => Postal.ParcelQuoteSMSG.FromProto(e.ParcelQuote),
      [Envelope.MessageOneofCase.ParcelSent] = e => Postal.ParcelSentSMSG.FromProto(e.ParcelSent),
      [Envelope.MessageOneofCase.ParcelArrived] = e => Postal.ParcelArrivedSMSG.FromProto(e.ParcelArrived),
      [Envelope.MessageOneofCase.RouteBoard] = e => Postal.RouteBoardSMSG.FromProto(e.RouteBoard),
      [Envelope.MessageOneofCase.PartyInvitation] = e => Party.PartyInvitationSMSG.FromProto(e.PartyInvitation),
      [Envelope.MessageOneofCase.PartyInfo] = e => Party.PartyInfoSMSG.FromProto(e.PartyInfo),
      [Envelope.MessageOneofCase.DisbandParty] = e => Party.DisbandPartySMSG.FromProto(e.DisbandParty),
      [Envelope.MessageOneofCase.GuildInfo] = e => Guild.GuildInfoSMSG.FromProto(e.GuildInfo),
      [Envelope.MessageOneofCase.GuildInvitation] = e => Guild.GuildInvitationSMSG.FromProto(e.GuildInvitation),
      [Envelope.MessageOneofCase.GuildLeft] = e => Guild.GuildLeftSMSG.FromProto(e.GuildLeft),
      [Envelope.MessageOneofCase.Compendium] = e => Compendium.CompendiumSMSG.FromProto(e.Compendium),
      [Envelope.MessageOneofCase.BestiaStorage] = e => BestiaStorage.BestiaStorageSMSG.FromProto(e.BestiaStorage),
      [Envelope.MessageOneofCase.CardAlbum] = e => Cards.CardAlbumSMSG.FromProto(e.CardAlbum),
      [Envelope.MessageOneofCase.CardDecks] = e => Cards.CardDecksSMSG.FromProto(e.CardDecks),
      [Envelope.MessageOneofCase.CardMatchChallenge] = e => Cards.CardMatchChallengeSMSG.FromProto(e.CardMatchChallenge),
      [Envelope.MessageOneofCase.CardMatchView] = e => Cards.CardMatchViewSMSG.FromProto(e.CardMatchView),
      [Envelope.MessageOneofCase.CardMatchEnd] = e => Cards.CardMatchEndSMSG.FromProto(e.CardMatchEnd),
      [Envelope.MessageOneofCase.Inn] = e => Inn.InnSMSG.FromProto(e.Inn),
      [Envelope.MessageOneofCase.GuildSkillCooldown] = e => Guild.GuildSkillCooldownSMSG.FromProto(e.GuildSkillCooldown),
      [Envelope.MessageOneofCase.GuildNotice] = e => Guild.GuildNoticeSMSG.FromProto(e.GuildNotice),
      [Envelope.MessageOneofCase.GuildLog] = e => Guild.GuildLogSMSG.FromProto(e.GuildLog),
    };

    public static IReadOnlyCollection<Envelope.MessageOneofCase> RoutedCases => Routes.Keys;

    /// <summary>The message for <paramref name="envelope"/>, or null for a case without a route.</summary>
    public static ISMSG Decode(Envelope envelope)
    {
      return Routes.TryGetValue(envelope.MessageCase, out var route) ? route(envelope) : null;
    }
  }
}
