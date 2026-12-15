extends Node
## Keeps the connection to the server and is responsible for scene changing
##
## Orchestrates login procedure and handles connection state and message translation
## and filtering to the various subsystems.
##
## An autoload: the connection outlives every scene, from login to the world and back.
##

signal master_info_received(master: MasterSMSG)
signal entity_received(message: EntitySMSG)
signal self_received(message: SelfSMSG)
## Every bestia the selected master owns, whole, whenever that set changes.
signal owned_bestias_received(message: OwnedBestiasSMSG)
## One owned bestia does something new: its status line changed.
signal bestia_activity_received(message: BestiaActivitySMSG)
## Something an owned bestia did, as its diary tells it, while the player plays.
signal bestia_news_received(message: BestiaNewsSMSG)
## What each owned bestia did since the master last logged out. Once, right after login.
signal away_report_received(message: AwayReportSMSG)
signal bestia_diary_received(message: BestiaDiarySMSG)
## The server confirmed which entity the player now controls.
signal active_entity_received(message: ActiveEntitySMSG)
## One of the player's own entities ended a journey, arrived or not.
signal journey_ended(message: JourneyEndedSMSG)
## A whole notebook collection, as asked for with [method notebook_list].
signal notebook_received(message: NotebookSMSG)
## One notebook entry written or deleted, here or in the web client.
signal notebook_changed(message: NotebookChangedSMSG)
## Treasure Sense found caches. See TreasureShimmerLayer.
signal treasure_shimmer_received(message: TreasureShimmerSMSG)
## A trap was sprung near us and the catch was rolled.
signal bestia_capture_received(message: BestiaCaptureSMSG)
signal chat_received(message: ChatSMSG)
## Emitted when the server wants a dialog shown. Account-scoped, not tied to an entity, so it is
## deliberately kept out of [signal entity_received]. Consumed by the DialogManager autoload.
signal dialog_received(message: DialogSMSG)
## Emitted when the server answers a crafting-skill activation with what can be made here. Account-scoped
## for the reason [signal dialog_received] is: it opens a window, and a window belongs to a client.
signal craftable_recipes_received(message: CraftableRecipesSMSG)
signal discovery_result_received(message: DiscoveryResultSMSG)
signal station_state_received(message: StationStateSMSG)
## One of the player's chests was opened. Its goods arrive as the chest's InventoryComponentSMSG.
signal storage_opened(message: StorageOpenedSMSG)
## Emitted when a townsperson says something and offers options back. Account-scoped for the reason
## [signal dialog_received] is: it opens a window, and a window belongs to a client rather than to an
## entity - the speaker travels inside the message as metadata.
signal conversation_received(message: ConversationSMSG)
## Emitted when a thing the player read answers with its text.
signal readable_received(message: ReadableSMSG)
## Emitted when the server tells every connected player something: a GM's words, or news of the world.
signal announcement_received(message: AnnouncementSMSG)
## The world ends. The server closes the connection after the message's seconds.
signal world_end_received(message: WorldEndSMSG)
## The server closed the connection because the world ended, while the final sequence plays on.
signal world_ended
signal operation_success(message: OperationSuccess)
signal operation_error(message: OperationError)
## Emitted when another player asks us to trade. Account-scoped for the reason [signal dialog_received] is:
## it raises a prompt, and a prompt belongs to a client rather than to an entity.
signal trade_request_received(message: TradeRequestSMSG)
## Emitted on every change to an open trade. A full snapshot each time - it opens the window, updates it and
## closes it, so the trade window never has to reconstruct state from a sequence.
signal trade_state_received(message: TradeStateSMSG)
## Emitted whenever a merchant's counter is (re)drawn. A full snapshot each time - it opens the window and
## updates it, and it arrives again after every trade so the price shown is the price that was just moved.
signal shop_offer_received(message: ShopOfferSMSG)
signal shop_quote_received(message: ShopQuoteSMSG)
signal auction_house_opened(message: AuctionHouseOpenSMSG)
## A Cartography cast opened the needle game at a theodolite.
signal survey_minigame_opened(message: SurveyMinigameSMSG)
## Resource Sense or Echo Sounding found something.
signal sense_marks_received(message: SenseMarksSMSG)
## A GM's view of the mana field and the event director, or an empty one when the GM turned it off.
signal gm_mana_layer_received(message: GmManaLayerSMSG)
## The map's markers changed, or the master just entered the world.
signal map_markers_changed(message: MapMarkersChangedSMSG)
signal faction_standing_received(message: FactionStandingSMSG)
signal temple_priest_offered(message: TemplePriestSMSG)
signal atonement_offered(message: AtonementOfferSMSG)
signal scry_sight_received(message: ScrySightSMSG)
## Sense read a monster's values.
signal monster_sensed(message: MonsterSenseSMSG)
signal auction_listings_received(message: AuctionListingsSMSG)
signal auction_purchased(message: AuctionPurchasedSMSG)
## A street stall as the viewer sees it: on pitching, on a click, and after every change.
signal street_stall_received(message: StreetStallSMSG)
signal trade_agreement_offered(message: TradeAgreementOfferSMSG)
signal trade_link_notice(message: TradeLinkNoticeSMSG)
## The Won & Bought window's contents, on request and after every collect or post.
signal pickups_received(message: PickupsSMSG)
## The name for the next Founder cast is free; the cast may start.
signal settlement_planned(message: SettlementPlannedSMSG)
## A standing city sign was clicked within reach.
signal settlement_sign_opened(message: SettlementSignSMSG)
signal town_works_opened(message: TownWorksSMSG)
signal settlement_offered(message: SettlementOfferSMSG)
signal empyrite_plant_offered(message: EmpyritePlantOfferSMSG)
signal stronghold_opened(message: StrongholdSMSG)
signal settlement_notice(message: SettlementNoticeSMSG)
signal spell_scrolls_received(message: SpellScrollsSMSG)
signal inscription_options_received(message: InscriptionOptionsSMSG)
## The played master's own Spell Bindings, on request and after each change.
signal spell_bindings_received(message: SpellBindingsSMSG)
## The played master's whole mailbox, on request and after a letter was thrown away.
## The played master's whole quest log, sent once it selected a master.
signal quest_log_received(message: QuestLogSMSG)
## One quest in the log changed, or left it.
signal quest_updated(message: QuestUpdatedSMSG)
## A blackboard's window opened, or its list changed while open.
signal blackboard_opened(message: BlackboardSMSG)
signal letters_received(message: LettersSMSG)
## A pigeon brought a letter to the played master.
signal letter_arrived(message: LetterArrivedSMSG)
signal letter_sent(message: LetterSentSMSG)
## A postmaster at work opened the post office, or answered a change of home office.
signal post_office_opened(message: PostOfficeOpenSMSG)
## The parcels to the played master, as seen from the post office the window is open at.
signal parcels_received(message: ParcelsSMSG)
signal parcel_quote_received(message: ParcelQuoteSMSG)
## A Breeding Farm of the played master, when clicked and on every change. An Incubator is a device.
signal breeding_farm_received(message: BreedingFarmSMSG)
## What an egg in the bag holds, the answer to [method inspect_egg].
signal bestia_egg_received(message: BestiaEggSMSG)
## A device of the played master, such as a Mana Harvester: when clicked (opened) and on every change.
signal device_state_received(message: DeviceStateSMSG)
## A mining shaft of the played master: when clicked (opened) and after every dig.
signal mining_shaft_received(message: MiningShaftSMSG)
## The orders of one owned bestia: the answer to [method get_bestia_orders], and on every change from anywhere.
signal bestia_orders_received(message: BestiaAiConfigSMSG)
## The played master's order presets and named places: the answer to [method get_order_book] and to every change of them.
signal order_book_received(message: OrderBookSMSG)
signal parcel_sent(message: ParcelSentSMSG)
## A pigeon says a parcel waits at an office.
signal parcel_arrived(message: ParcelArrivedSMSG)
signal route_board_received(message: RouteBoardSMSG)
## Every party message: the roster, an invitation, the party ending for us. The party window listens.
signal party_message_received(message: PartySMSG)
## Every guild message: the guild, an invitation, leaving it. The guild window listens.
signal guild_message_received(message: GuildSMSG)
## The selected master's Bestia Compendium, on request and after every new sighting or catch.
signal compendium_received(message: CompendiumSMSG)
## The selected master's bestia storage: on request, at a keeper's counter, and after every summon, swap or release.
signal bestia_storage_received(message: BestiaStorageSMSG)
signal card_album_received(message: CardAlbumSMSG)
## The master's card decks and owned cards: on request and after every save or delete.
signal card_decks_received(message: CardDecksSMSG)
## Another master challenges this one to a card match.
signal card_match_challenge_received(message: CardMatchChallengeSMSG)
## The own view of a running card match, after every move of either master.
signal card_match_view_received(message: CardMatchViewSMSG)
signal card_match_ended(message: CardMatchEndSMSG)
signal inn_received(message: InnSMSG)
## Emitted whenever the server re-syncs the pending logout countdown (seconds until despawn).
signal logout_countdown_received(remaining_seconds: float)
## Emitted when the server aborts a pending logout (player moved / used a skill / took damage).
signal logout_cancelled()
## Emitted once the system browser has been opened for a passkey login, so the UI can offer a way out
## of a wait that is otherwise entirely off-screen.
signal passkey_browser_opened()
## Emitted when a passkey login ends without a token. Carries a message meant for the player.
signal passkey_login_failed(reason: String)
## Emitted when a stored session could not be resumed and has been discarded, so the browser is the only way
## left in. Not an error: this is what the end of a token's life looks like.
signal session_resume_unavailable()
## Emitted when the game cannot start because a new world is being born. The stored session is kept.
signal world_rebirth_underway()
## Emitted once the zone has accepted this connection.
signal authenticated()

enum ConnectionState {DISCONNECTED, CONNECTED_NOT_AUTHED, CONNECTED_AUTHED}
enum ConnectionError {NO_ERROR, ZONE_CONNECTION_LOST, PROTOCOL_MISMATCH}

@onready var _socket = $BnetSocket
@onready var _passkey_login = $PasskeyLogin
@onready var _ping_timer: Timer = $PingTimer

## Watches the terrain stream and drives SceneManager's loading screen while the world arrives.
##
## Here rather than in Game.tscn because it has to outlive it: the watch starts before the game scene
## exists, and a teleport restarts it with no scene change at all.
@onready var world_load: WorldLoadWatcher = $WorldLoadWatcher


var Authentication = load("res://Bnet/Message/Authentication.cs")
var GetMasterCMSG = load("res://Bnet/Message/Master/GetMasterCMSG.cs")
var GetSelfCMSG = load("res://Bnet/Message/Master/GetSelfCMSG.cs")
var SelectMasterCMSG = load("res://Bnet/Message/Master/SelectMasterCMSG.cs")
var CreateMasterCMSG = load("res://Bnet/Message/Master/CreateMasterCMSG.cs")
var DeleteMasterCMSG = load("res://Bnet/Message/Master/DeleteMasterCMSG.cs")
var AttackEntityCMSG = load("res://Bnet/Message/Entity/AttackEntityCMSG.cs")
var MoveEntityCMSG = load("res://Bnet/Message/Entity/MoveEntityCMSG.cs")
var NotebookListCMSG = load("res://Bnet/Message/Notebook/NotebookListCMSG.cs")
var NotebookPutCMSG = load("res://Bnet/Message/Notebook/NotebookPutCMSG.cs")
var NotebookDeleteCMSG = load("res://Bnet/Message/Notebook/NotebookDeleteCMSG.cs")
var SelectActiveEntityCMSG = load("res://Bnet/Message/Entity/SelectActiveEntityCMSG.cs")
var EmoteCMSG = load("res://Bnet/Message/Entity/EmoteCMSG.cs")
var GetInventoryCMSG = load("res://Bnet/Message/Inventory/GetInventoryCMSG.cs")
var GetSkillsCMSG = load("res://Bnet/Message/Master/GetSkillsCMSG.cs")
var ActivateSkillCMSG = load("res://Bnet/Message/Master/ActivateSkillCMSG.cs")
var CancelStatusEffectCMSG = load("res://Bnet/Message/Master/CancelStatusEffectCMSG.cs")
var SurveyStopsCMSG = load("res://Bnet/Message/Survey/SurveyStopsCMSG.cs")
var InvestSkillPointCMSG = load("res://Bnet/Message/Master/InvestSkillPointCMSG.cs")
var UseItemCMSG = load("res://Bnet/Message/Inventory/UseItemCMSG.cs")
## Not a message: the argument bag a scripted item fills before one of the above is sent.
var ScriptArgsCls = load("res://Bnet/Message/ScriptArgs.cs")
var DropItemCMSG = load("res://Bnet/Message/Inventory/DropItemCMSG.cs")
var TransferItemCMSG = load("res://Bnet/Message/Inventory/TransferItemCMSG.cs")
var LootItemCMSG = load("res://Bnet/Message/Inventory/LootItemCMSG.cs")
var EquipItemCMSG = load("res://Bnet/Message/Inventory/EquipItemCMSG.cs")
var UnequipItemCMSG = load("res://Bnet/Message/Inventory/UnequipItemCMSG.cs")
var SetQuiverCMSG = load("res://Bnet/Message/Inventory/SetQuiverCMSG.cs")
var RequestLogoutCMSG = load("res://Bnet/Message/System/RequestLogoutCMSG.cs")
var RespawnCMSG = load("res://Bnet/Message/System/RespawnCMSG.cs")
var InteractCMSG = load("res://Bnet/Message/System/InteractCMSG.cs")
var ConversationChoiceCMSG = load("res://Bnet/Message/System/ConversationChoiceCMSG.cs")
var CollectPropCMSG = load("res://Bnet/Message/Map/CollectPropCMSG.cs")
var DigCMSG = load("res://Bnet/Message/Map/DigCMSG.cs")
var InteractEntityCMSG = load("res://Bnet/Message/Map/InteractEntityCMSG.cs")
var CraftItemCMSG = load("res://Bnet/Message/Crafting/CraftItemCMSG.cs")
var DiscoverRecipeCMSG = load("res://Bnet/Message/Crafting/DiscoverRecipeCMSG.cs")
var CancelCraftCMSG = load("res://Bnet/Message/Crafting/CancelCraftCMSG.cs")
var OpenCraftingCMSG = load("res://Bnet/Message/Crafting/OpenCraftingCMSG.cs")
var AddWoodCMSG = load("res://Bnet/Message/Crafting/AddWoodCMSG.cs")
var QueueCraftCMSG = load("res://Bnet/Message/Crafting/QueueCraftCMSG.cs")
var CancelQueueEntryCMSG = load("res://Bnet/Message/Crafting/CancelQueueEntryCMSG.cs")
var SetStationWorkerCMSG = load("res://Bnet/Message/Crafting/SetStationWorkerCMSG.cs")
var RequestTradeCMSG = load("res://Bnet/Message/Trade/RequestTradeCMSG.cs")
var AnswerTradeRequestCMSG = load("res://Bnet/Message/Trade/AnswerTradeRequestCMSG.cs")
var OfferTradeItemCMSG = load("res://Bnet/Message/Trade/OfferTradeItemCMSG.cs")
var RetractTradeItemCMSG = load("res://Bnet/Message/Trade/RetractTradeItemCMSG.cs")
var SetTradeLockCMSG = load("res://Bnet/Message/Trade/SetTradeLockCMSG.cs")
var ConfirmTradeCMSG = load("res://Bnet/Message/Trade/ConfirmTradeCMSG.cs")
var CancelTradeCMSG = load("res://Bnet/Message/Trade/CancelTradeCMSG.cs")
var OpenShopCMSG = load("res://Bnet/Message/Shop/OpenShopCMSG.cs")
var ShopTradeCMSG = load("res://Bnet/Message/Shop/ShopTradeCMSG.cs")
var ShopQuoteCMSG = load("res://Bnet/Message/Shop/ShopQuoteCMSG.cs")
var SearchAuctionsCMSG = load("res://Bnet/Message/Auction/SearchAuctionsCMSG.cs")
var BuyAuctionListingCMSG = load("res://Bnet/Message/Auction/BuyAuctionListingCMSG.cs")
var StallListCMSG = load("res://Bnet/Message/Stall/StallListCMSG.cs")
var StallUnlistCMSG = load("res://Bnet/Message/Stall/StallUnlistCMSG.cs")
var StallBuyCMSG = load("res://Bnet/Message/Stall/StallBuyCMSG.cs")
var ListAuctionItemCMSG = load("res://Bnet/Message/Auction/ListAuctionItemCMSG.cs")
var BidAuctionCMSG = load("res://Bnet/Message/Auction/BidAuctionCMSG.cs")
var AnswerTradeAgreementCMSG = load("res://Bnet/Message/Auction/AnswerTradeAgreementCMSG.cs")
var CutTradeLinkCMSG = load("res://Bnet/Message/Auction/CutTradeLinkCMSG.cs")
var RequestPickupsCMSG = load("res://Bnet/Message/Auction/RequestPickupsCMSG.cs")
var CollectPickupCMSG = load("res://Bnet/Message/Auction/CollectPickupCMSG.cs")
var PostPickupCMSG = load("res://Bnet/Message/Auction/PostPickupCMSG.cs")
var CancelAuctionListingCMSG = load("res://Bnet/Message/Auction/CancelAuctionListingCMSG.cs")
var SetAuctionFeeCMSG = load("res://Bnet/Message/Auction/SetAuctionFeeCMSG.cs")
var CollectAuctionTillCMSG = load("res://Bnet/Message/Auction/CollectAuctionTillCMSG.cs")
var TearDownAuctionHouseCMSG = load("res://Bnet/Message/Auction/TearDownAuctionHouseCMSG.cs")
var PlanSettlementCMSG = load("res://Bnet/Message/Settlement/PlanSettlementCMSG.cs")
var TearDownSettlementCMSG = load("res://Bnet/Message/Settlement/TearDownSettlementCMSG.cs")
var OfferSettlementCMSG = load("res://Bnet/Message/Settlement/OfferSettlementCMSG.cs")
var AnswerSettlementOfferCMSG = load("res://Bnet/Message/Settlement/AnswerSettlementOfferCMSG.cs")
var RepairStructureCMSG = load("res://Bnet/Message/Settlement/RepairStructureCMSG.cs")
var SpellScrollsCMSG = load("res://Bnet/Message/SpellScroll/SpellScrollsCMSG.cs")
var InscriptionOptionsCMSG = load("res://Bnet/Message/SpellScroll/InscriptionOptionsCMSG.cs")
var SpellBindingsCMSG = load("res://Bnet/Message/SpellBinding/SpellBindingsCMSG.cs")
var SendLetterCMSG = load("res://Bnet/Message/Postal/SendLetterCMSG.cs")
var RequestLettersCMSG = load("res://Bnet/Message/Postal/RequestLettersCMSG.cs")
var ReadLetterCMSG = load("res://Bnet/Message/Postal/ReadLetterCMSG.cs")
var DeleteLetterCMSG = load("res://Bnet/Message/Postal/DeleteLetterCMSG.cs")
var AbandonQuestCMSG = load("res://Bnet/Message/Quest/AbandonQuestCMSG.cs")
var DecideQuestCMSG = load("res://Bnet/Message/Quest/DecideQuestCMSG.cs")
var SetHomePostOfficeCMSG = load("res://Bnet/Message/Postal/SetHomePostOfficeCMSG.cs")
var UpgradeOfficeCMSG = load("res://Bnet/Message/Postal/UpgradeOfficeCMSG.cs")
var QuoteParcelCMSG = load("res://Bnet/Message/Postal/QuoteParcelCMSG.cs")
var SendParcelCMSG = load("res://Bnet/Message/Postal/SendParcelCMSG.cs")
var CollectParcelCMSG = load("res://Bnet/Message/Postal/CollectParcelCMSG.cs")
var RefuseParcelCMSG = load("res://Bnet/Message/Postal/RefuseParcelCMSG.cs")
var ForwardParcelCMSG = load("res://Bnet/Message/Postal/ForwardParcelCMSG.cs")
var StartBreedingCMSG = load("res://Bnet/Message/Breeding/StartBreedingCMSG.cs")
var ReleaseBreedingPairCMSG = load("res://Bnet/Message/Breeding/ReleaseBreedingPairCMSG.cs")
var TakeEggCMSG = load("res://Bnet/Message/Breeding/TakeEggCMSG.cs")
var DeviceLoadCMSG = load("res://Bnet/Message/Device/DeviceLoadCMSG.cs")
var DeviceTakeCMSG = load("res://Bnet/Message/Device/DeviceTakeCMSG.cs")
var InspectEggCMSG = load("res://Bnet/Message/Breeding/InspectEggCMSG.cs")
var GetBestiaOrdersCMSG = load("res://Bnet/Message/Master/GetBestiaOrdersCMSG.cs")
var GetBestiaDiaryCMSG = load("res://Bnet/Message/Master/GetBestiaDiaryCMSG.cs")
var RenameBestiaCMSG = load("res://Bnet/Message/Master/RenameBestiaCMSG.cs")
var SetBestiaAiConfigCMSG = load("res://Bnet/Message/Master/SetBestiaAiConfigCMSG.cs")
var GetOrderBookCMSG = load("res://Bnet/Message/Master/GetOrderBookCMSG.cs")
var SaveOrderPresetCMSG = load("res://Bnet/Message/Master/SaveOrderPresetCMSG.cs")
var DeleteOrderPresetCMSG = load("res://Bnet/Message/Master/DeleteOrderPresetCMSG.cs")
var SaveWorkAreaCMSG = load("res://Bnet/Message/Master/SaveWorkAreaCMSG.cs")
var TakeParcelsCMSG = load("res://Bnet/Message/Postal/TakeParcelsCMSG.cs")
var RequestPartyInfoCMSG = load("res://Bnet/Message/Party/RequestPartyInfoCMSG.cs")
var CreatePartyCMSG = load("res://Bnet/Message/Party/CreatePartyCMSG.cs")
var RequestPartyInvitationCMSG = load("res://Bnet/Message/Party/RequestPartyInvitationCMSG.cs")
var AcceptPartyInviteCMSG = load("res://Bnet/Message/Party/AcceptPartyInviteCMSG.cs")
var DeclinePartyInviteCMSG = load("res://Bnet/Message/Party/DeclinePartyInviteCMSG.cs")
var LeavePartyCMSG = load("res://Bnet/Message/Party/LeavePartyCMSG.cs")
var RemovePartyMemberCMSG = load("res://Bnet/Message/Party/RemovePartyMemberCMSG.cs")
var SetPartyExpShareCMSG = load("res://Bnet/Message/Party/SetPartyExpShareCMSG.cs")
var SetPartyLootShareCMSG = load("res://Bnet/Message/Party/SetPartyLootShareCMSG.cs")
var RequestGuildInfoCMSG = load("res://Bnet/Message/Guild/RequestGuildInfoCMSG.cs")
var RequestCompendiumCMSG = load("res://Bnet/Message/Compendium/RequestCompendiumCMSG.cs")
var OpenBestiaStorageCMSG = load("res://Bnet/Message/BestiaStorage/OpenBestiaStorageCMSG.cs")
var SummonStoredBestiaCMSG = load("res://Bnet/Message/BestiaStorage/SummonStoredBestiaCMSG.cs")
var SwapStoredBestiaCMSG = load("res://Bnet/Message/BestiaStorage/SwapStoredBestiaCMSG.cs")
var ReleaseStoredBestiaCMSG = load("res://Bnet/Message/BestiaStorage/ReleaseStoredBestiaCMSG.cs")
var OpenCardAlbumCMSG = load("res://Bnet/Message/Cards/OpenCardAlbumCMSG.cs")
var PutCardsInAlbumCMSG = load("res://Bnet/Message/Cards/PutCardsInAlbumCMSG.cs")
var TakeCardsFromAlbumCMSG = load("res://Bnet/Message/Cards/TakeCardsFromAlbumCMSG.cs")
var GetCardDecksCMSG = load("res://Bnet/Message/Cards/GetCardDecksCMSG.cs")
var SaveCardDeckCMSG = load("res://Bnet/Message/Cards/SaveCardDeckCMSG.cs")
var DeleteCardDeckCMSG = load("res://Bnet/Message/Cards/DeleteCardDeckCMSG.cs")
var CardMatchActionCMSG = load("res://Bnet/Message/Cards/Match/CardMatchActionCMSG.cs")
var ChallengeCardMatchCMSG = load("res://Bnet/Message/Cards/Match/ChallengeCardMatchCMSG.cs")
var AnswerCardMatchCMSG = load("res://Bnet/Message/Cards/Match/AnswerCardMatchCMSG.cs")
var SetInnSavePointCMSG = load("res://Bnet/Message/Inn/SetInnSavePointCMSG.cs")
var TendBestiasCMSG = load("res://Bnet/Message/Inn/TendBestiasCMSG.cs")
var CreateGuildCMSG = load("res://Bnet/Message/Guild/CreateGuildCMSG.cs")
var InviteToGuildCMSG = load("res://Bnet/Message/Guild/InviteToGuildCMSG.cs")
var AnswerGuildInviteCMSG = load("res://Bnet/Message/Guild/AnswerGuildInviteCMSG.cs")
var LeaveGuildCMSG = load("res://Bnet/Message/Guild/LeaveGuildCMSG.cs")
var KickGuildMemberCMSG = load("res://Bnet/Message/Guild/KickGuildMemberCMSG.cs")
var SetGuildMemberRankCMSG = load("res://Bnet/Message/Guild/SetGuildMemberRankCMSG.cs")
var SaveGuildRankCMSG = load("res://Bnet/Message/Guild/SaveGuildRankCMSG.cs")
var DeleteGuildRankCMSG = load("res://Bnet/Message/Guild/DeleteGuildRankCMSG.cs")
var InvestGuildSkillCMSG = load("res://Bnet/Message/Guild/InvestGuildSkillCMSG.cs")
var DisbandGuildCMSG = load("res://Bnet/Message/Guild/DisbandGuildCMSG.cs")
var RequestGuildLogCMSG = load("res://Bnet/Message/Guild/RequestGuildLogCMSG.cs")
var RequestFactionStandingCMSG = load("res://Bnet/Message/Faction/RequestFactionStandingCMSG.cs")
var StrongholdTabCMSG = load("res://Bnet/Message/Stronghold/StrongholdTabCMSG.cs")
var SetGuildMotdCMSG = load("res://Bnet/Message/Guild/SetGuildMotdCMSG.cs")
var SetGuildEmblemCMSG = load("res://Bnet/Message/Guild/SetGuildEmblemCMSG.cs")
var TransferGuildLeadershipCMSG = load("res://Bnet/Message/Guild/TransferGuildLeadershipCMSG.cs")
var LiftGuildExpulsionCMSG = load("res://Bnet/Message/Guild/LiftGuildExpulsionCMSG.cs")
var CastLineCMSG = load("res://Bnet/Message/Fishing/CastLineCMSG.cs")
var StrikeLineCMSG = load("res://Bnet/Message/Fishing/StrikeLineCMSG.cs")
var Ping = load("res://Bnet/Message/Ping.cs")
var ChunkStreamManagerScript = load("res://Game/World/ChunkStreamManager.cs")
var IntroConnectorScript = load("res://Intro/IntroConnector.cs")
var WeatherStateScript = load("res://Game/World/WeatherState.cs")
var WorldClockScript = load("res://Game/World/WorldClock.cs")

var _connection_state : ConnectionState = ConnectionState.DISCONNECTED

## Smoothed round trip to the server, in milliseconds, or -1 before the first measurement.
##
## Measured without any help from the protocol: Ping and Pong carry nothing, and they do not need to, because
## the client is the one that knows when it sent the ping. One ping is in flight at a time, so a single send
## time is enough to attribute the answer - a stale pong with nothing outstanding is ignored rather than
## timed against the wrong ping. [member rtt_ms] is the raw last sample this is smoothed from.
##
## Exponentially smoothed, because a single sample is mostly scheduler noise. [member latency_jitter_msec] is
## the mean deviation from that average, which is the number that says whether a walk should look smooth.
var latency_msec: float = -1.0
var latency_jitter_msec: float = 0.0

const _LATENCY_SMOOTHING: float = 0.2


## The server tick of the state batch being handled, or of the last one; 0 before the first. Lets a correction
## line set the server's time between two messages beside the client's.
func server_tick() -> int:
	return _socket.LastServerTick

## Client-side terrain streaming: reconciles chunk manifests, decodes payloads, applies patches.
##
## Created here in code rather than added to ConnectionManager.tscn, because a scene node needs a
## resource uid that only the Godot editor can mint. It subscribes to BnetSocket's MessageReceived
## itself, so no signal wiring in the scene is needed.
##
## Note that a signal fans out to every listener, so terrain messages DO also reach
## _on_bnet_socket_message_received below - which is why that handler has a MapSMSG branch. It went
## without one for a while and reported every chunk as unidentified.
var chunk_stream: Node = null

## Integrates WeatherSMSG into the global shader parameters the terrain shader reads.
##
## Created here for the same reason chunk_stream is, and it also has to outlive the Game scene: weather arrives
## whenever the server sends it, which includes while the player is choosing a master.
var weather: Node = null

## The world calendar, anchored by WorldInfoSMSG and run forward locally.
##
## Created here for the reason weather is, and it also has to outlive the Game scene: the world info arrives
## on authentication, which is before a master has even been picked. The HUD clock connects to its
## [signal WorldClock.TimeChanged] and calls PublishNow() once, because by then the anchor is long since set.
var world_clock: Node = null

# Signed JWT obtained from the login server, sent to the zone during the auth handshake.
var _login_token: String = ""

# Credential for this client's REST calls, handed over by the zone in AuthenticationSuccess.
var _http_ticket: String = ""

var last_connection_error: ConnectionError = ConnectionError.NO_ERROR

## Round trip of the last answered ping, or -1 before the first pong.
var rtt_ms: int = -1
var _ping_sent_at_ms: int = -1

var selected_master_info: MasterInfo = null
## The last report of what the owned bestias did while the master was away. Kept, because it arrives with the login
## and may come before the window that shows it exists.
var last_away_report: AwayReportSMSG = null
## From the first SelfSMSG; 0 before it. A loot claim names the accounts that may pick a drop up.
var account_id: int = 0

const _GAME_SCENE := "res://Game/Game.tscn"
const _INTRO_SCENE := "res://Intro/IntroGame.tscn"

## True while the intro runs against the zone inside the client.
var _in_intro: bool = false

## The intro's link to its zone while the intro runs; its [code]Cue[/code] signal carries the story's effects to
## [code]intro_stage.gd[/code].
var intro_connector: RefCounted = null

# Set while we deliberately drop the connection (logout to main menu) so the socket-closed handler
# routes to the main menu instead of the "connection lost" screen.
var _intentional_disconnect: bool = false

# A socket that drops in the world is reopened without asking: the node may have restarted, or the login server
# may send this account to another node now.
const _MAX_RECONNECT_ATTEMPTS := 5
const _RECONNECT_WAIT_SEC := 2.0
var _reconnecting: bool = false
# True from the master select until the socket closes; [member selected_master_info] outlives both.
var _master_entered_world: bool = false
var _reconnect_attempts: int = 0

const _REBIRTH_SCENE := "res://Menu/Rebirth/Rebirth.tscn"

# Set once the final sequence started, so the world end's disconnect leaves the player on it instead of the
# "connection lost" screen.
var _world_end_seen: bool = false


func _ready() -> void:
	chunk_stream = ChunkStreamManagerScript.new()
	chunk_stream.name = "ChunkStreamManager"
	add_child(chunk_stream)
	chunk_stream.Attach(_socket)
	# Terrain streaming is network traffic, so it answers to the same setting the socket does rather
	# than to a switch of its own.
	chunk_stream.VerboseChunkLog = SettingsManager.get_instance().net_log_mode == "detail"

	weather = WeatherStateScript.new()
	weather.name = "WeatherState"
	add_child(weather)
	weather.Attach(_socket)
	chunk_stream.Weather = weather

	world_clock = WorldClockScript.new()
	world_clock.name = "WorldClock"
	add_child(world_clock)
	world_clock.Attach(_socket)
	# The ground marks fade on the world's calendar, so the stream reads the second off this clock.
	chunk_stream.AttachClock(world_clock)

	world_load.attach(self)


## Credential for this client's REST calls, or empty before the zone has authenticated this connection.
##
## Not the login JWT, which is what this used to be: that token expires an hour after the login server issued
## it, and the socket only judges it once at the handshake - so the game carried on working while every map
## request started coming back 401. The zone mints this one per connection and forgets it when the connection
## goes, so it cannot expire underneath a client that is still playing.
##
## The map is the only thing behind HTTP today, hence the generic name: anything else put there wants this
## same ticket rather than a scheme of its own.
func http_ticket() -> String:
	return _http_ticket


func disconnect_from_server() -> void:
	_socket.DisconnectFromServer()


## Requests the delayed logout countdown to start for the active master. Progress arrives via
## [signal logout_countdown_received]; completion is the master vanishing; abort via
## [signal logout_cancelled].
func request_logout() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestLogoutCMSG.new())


## Cancels a pending logout. Reuses an empty-path move ("stop where I stand"), which the server
## already treats as player activity and so removes the logout intent — no dedicated message needed.
func cancel_logout() -> void:
	assert(is_ready_to_send())
	var entity_manager := EntityManager.get_instance()
	if entity_manager == null:
		return
	var msg = MoveEntityCMSG.new()
	msg.EntityId = entity_manager.get_controlled_entity_id()
	_socket.SendMessage(msg)


## Asks the server to revive the active entity at its save point. Only meaningful while that entity
## is dead; the server refuses it silently otherwise. Confirmation is its DeadComponentSMSG arriving
## with Removed = true.
func request_respawn() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RespawnCMSG.new())


## Deliberately disconnects and returns to the main menu (used by the logout flow), bypassing the
## connection-lost screen.
func disconnect_to_main_menu() -> void:
	_intentional_disconnect = true
	_socket.DisconnectFromServer()


## Shared tail of every login method. The zone only ever sees a signed JWT, so how it was obtained -
## passkey, later a wallet signature - stops mattering here.
func _accept_login_token(token: String) -> void:
	if _reconnecting:
		_login_token = token
		_connect_to_zone()
		return

	_login_token = token

	# We have a valid JWT now. Go to master select (blocked until the zone confirms auth) and connect.
	SceneManager.goto_scene("res://Menu/MasterSelect/MasterSelect.tscn", true)
	# A real round trip to the zone, and nothing about it is measurable from here - so a caption and
	# no figure. Taken down again in the AuthenticationSuccess branch that unblocks the transition.
	SceneManager.show_loading("Signing in...")

	_connect_to_zone()


func _connect_to_zone() -> void:
	# Applied here rather than left to BnetSocket's own exported defaults, so the socket and the two
	# HTTP endpoints are all named by one settings file instead of one of the three needing a rebuild.
	var settings := SettingsManager.get_instance()
	var endpoint := ZoneEndpoint.parse(_passkey_login.ZoneEndpoint, settings.game_server_host, settings.game_server_port)
	_socket.ServerName = endpoint.host
	_socket.Port = endpoint.port
	_socket.NetLogMode = settings.net_log_mode
	_socket.NetLogFilter = settings.net_log_filter
	_socket.ConnectToServer()


## Starts the intro offline: the socket talks to a zone inside the client, and the premade master enters its
## world without a login or master selection.
func start_intro() -> void:
	assert(_connection_state == ConnectionState.DISCONNECTED)
	last_connection_error = ConnectionError.NO_ERROR
	_login_token = ""
	_in_intro = true

	var settings := SettingsManager.get_instance()
	_socket.NetLogMode = settings.net_log_mode
	_socket.NetLogFilter = settings.net_log_filter

	# The intro's hints show on every run, without asking first.
	TutorialProgress.reset(login_account_key(), current_master_key())
	TutorialProgress.set_enabled(login_account_key(), current_master_key(), true)

	intro_connector = IntroConnectorScript.new()
	intro_connector.Connect(_socket)
	await authenticated
	_enter_world(intro_connector.Master(), _INTRO_SCENE)


## Signs in with a passkey. The system browser does the WebAuthn ceremony and hands back a one-time
## code, which [PasskeyLoginService] exchanges for a signed JWT.
##
## This is also how a new account is made: the page offers signing in, creating an account and
## recovering one, so the menu needs no separate entry point for registration.
func login_with_passkey() -> void:
	assert(_connection_state == ConnectionState.DISCONNECTED)
	last_connection_error = ConnectionError.NO_ERROR
	_passkey_login.StartLogin(SettingsManager.get_instance().login_server_url)


## Whether a stored session exists, i.e. whether signing in can skip the browser.
func has_stored_session() -> bool:
	return _passkey_login.HasStoredSession()


## Uses the stored session instead of the browser. Ends in the same place a passkey login does, or in
## [signal session_resume_unavailable] if the server would not take the token.
func resume_session() -> void:
	assert(_connection_state == ConnectionState.DISCONNECTED)
	last_connection_error = ConnectionError.NO_ERROR
	_passkey_login.TryResume(SettingsManager.get_instance().login_server_url)


## Discards the stored session here and on the server, so the next start needs a passkey again.
func sign_out() -> void:
	_passkey_login.SignOut(SettingsManager.get_instance().login_server_url)


## Abandons an in-flight passkey login. The browser tab is left alone - we cannot close it, and the
## login session expires on the server by itself.
func cancel_passkey_login() -> void:
	_passkey_login.Cancel()


func _on_passkey_awaiting_browser() -> void:
	passkey_browser_opened.emit()


func _on_passkey_login_succeeded(token: String) -> void:
	_accept_login_token(token)


func _on_passkey_login_failed(reason: String) -> void:
	printerr("ConnectionManager: passkey login failed: ", reason)
	if _reconnecting:
		# The login server may be restarting too.
		_reconnect_or_give_up()
		return
	passkey_login_failed.emit(reason)


func _on_passkey_resume_unavailable() -> void:
	if _reconnecting:
		_give_up_reconnect()
		return
	session_resume_unavailable.emit()


func _on_passkey_world_rebirth() -> void:
	_reconnecting = false
	_reconnect_attempts = 0
	world_rebirth_underway.emit()
	goto_rebirth()


## The screen that waits out a new world's birth and tries again by itself. Stays put when already on it.
func goto_rebirth() -> void:
	if get_tree().current_scene != null and get_tree().current_scene.scene_file_path == _REBIRTH_SCENE:
		return
	SceneManager.goto_scene(_REBIRTH_SCENE)


## True for a socket that dropped in the world without the zone naming a reason. A named reason (a kick, a
## second login, an old client) is the zone's decision and is not argued with.
func _should_reconnect(was_in_world: bool) -> bool:
	if _socket.LastDisconnectReason != "" or selected_master_info == null:
		return false
	return (was_in_world or _reconnecting) and has_stored_session()


func _reconnect_or_give_up() -> void:
	if _reconnect_attempts >= _MAX_RECONNECT_ATTEMPTS:
		_give_up_reconnect()
		return

	_reconnecting = true
	_reconnect_attempts += 1
	SceneManager.show_loading("Connection lost. Reconnecting (%d/%d)..." % [_reconnect_attempts, _MAX_RECONNECT_ATTEMPTS])
	await get_tree().create_timer(_RECONNECT_WAIT_SEC * _reconnect_attempts).timeout

	# A new token: the old one is spent, and the login server names the node to go to now.
	if _reconnecting:
		_passkey_login.TryResume(SettingsManager.get_instance().login_server_url)


func _give_up_reconnect() -> void:
	_reconnecting = false
	_reconnect_attempts = 0
	SceneManager.hide_loading(false)
	_goto_connection_lost(ConnectionError.ZONE_CONNECTION_LOST)


## Back to the main menu, where a popup says why; it waits for the menu to be revealed.
func _goto_connection_lost(last_error: ConnectionError) -> void:
	last_connection_error = last_error
	SceneManager.goto_scene("res://Menu/Main/Main.tscn")
	if last_error == ConnectionError.PROTOCOL_MISMATCH:
		Notices.ask(Notices.Kind.ERROR, "Client outdated", "This client is outdated. Please update it to play.")
	else:
		Notices.ask(Notices.Kind.ERROR, "Connection lost",
			"The connection to the server was lost. Sign in again to continue.")


func list_bestia_master() -> void:
	assert(is_ready_to_send())
	var msg = GetMasterCMSG.new()
	_socket.SendMessage(msg)


func get_self() -> void:
	assert(is_ready_to_send())
	var msg = GetSelfCMSG.new()
	_socket.SendMessage(msg)


func get_inventory() -> void:
	assert(is_ready_to_send())
	var msg = GetInventoryCMSG.new()
	_socket.SendMessage(msg)


func get_skills() -> void:
	assert(is_ready_to_send())
	var msg = GetSkillsCMSG.new()
	_socket.SendMessage(msg)


## [param args] carries a choice the skill asked for before the cast - an element, an item, a listing. What the
## numbers mean is the skill's own business; the server parses and checks them as user input.
func activate_skill(
	attack_id: int,
	skill_level: int,
	target_position: Vector3 = Vector3.ZERO,
	target_entity_id: int = 0,
	args := PackedInt64Array()
) -> void:
	assert(is_ready_to_send())
	var msg = ActivateSkillCMSG.new()
	msg.AttackId = attack_id
	msg.SkillLevel = skill_level
	msg.TargetPosition = target_position
	msg.TargetEntityId = target_entity_id
	msg.Args = args
	_socket.SendMessage(msg)


## Drops a buff from the controlled entity. The server decides whether it is the bearer's to end.
func cancel_status_effect(effect_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CancelStatusEffectCMSG.new()
	msg.EffectId = effect_id
	_socket.SendMessage(msg)


## The player's stops in a survey's needle game, one per round, in milliseconds since that round began.
func send_survey_stops(structure_id: int, stops_ms: PackedInt64Array) -> void:
	assert(is_ready_to_send())
	var msg = SurveyStopsCMSG.new()
	msg.StructureId = structure_id
	msg.StopsMs = stops_ms
	_socket.SendMessage(msg)


## Spends one or more skill points across one or more skill tree nodes in a single batch.
## [param investments] is an Array of {"attack_id": int, "amount": int} dictionaries.
func invest_skill_points(investments: Array) -> void:
	assert(is_ready_to_send())
	var msg = InvestSkillPointCMSG.new()
	var points: Array = []
	for investment in investments:
		points.append({"attack_id": investment["attack_id"], "amount": investment["amount"]})
	msg.InvestedPoints = points
	_socket.SendMessage(msg)


## Spends one or more status points across one or more base status attributes in a single batch.
## [param investments] is an Array of {"attribute": StatusAttribute ordinal, "amount": int}
## dictionaries (see Game/UI/StatusPoints/status_attribute.gd for the ordinal values).
func invest_status_points(investments: Array) -> void:
	assert(is_ready_to_send())
	var msg = InvestStatusPointCMSG.new()
	var points: Array = []
	for investment in investments:
		points.append({"attribute": investment["attribute"], "amount": investment["amount"]})
	msg.InvestedPoints = points
	_socket.SendMessage(msg)


## Moves the controlled entity to a ground position it can see, walking there tile by tile at once.
## TODO this is bullshit to do this in the connection manager !!! do this in the game and only send the path.
func move_to(destination: Vector3) -> void:
	assert(is_ready_to_send())

	var entity_manager := EntityManager.get_instance()
	var owned_entity = entity_manager.get_controlled_entity() if entity_manager else null
	if owned_entity == null:
		printerr("ConnectionManager: cannot move, no owned entity yet")
		return

	# Moving cancels a cast server-side, so movement clicks are swallowed while channelling rather
	# than silently throwing the cast away. Gated here rather than in the mouse state so every caller
	# is covered; cancel_logout() sends its empty stop directly and is deliberately unaffected.
	if owned_entity.is_casting():
		return

	# Rooted: the server refuses the walk, so a predicted one would only snap back.
	if owned_entity.speed() <= 0.0:
		return

	# Mid-walk the route starts on the tile being stepped onto, and goes out with that tile in front so the
	# server joins it onto the walk there - see Entity.joining_tile. Otherwise from the logical position, not
	# the rendered one: the path is rounded to whole tiles on the way out (Vec3Convert), and the rendered
	# position carries a sub-voxel ground correction that can round the starting tile to the wrong side of a
	# boundary.
	var join: Vector3 = owned_entity.joining_tile()
	var walking := join.is_finite()
	var start: Vector3 = join if walking else owned_entity.get_logical_position()
	var drawn := PathCalculator.calculate_tile_path(start, destination)
	if drawn.is_empty():
		return

	# Only as far as the server will walk it. Predicting a step it refuses - into a slope, out over deep water -
	# had the body walk on and then be pulled back to where the server stopped. The click still goes out whole:
	# the destination is the server's to plan a way round to, and its path takes over from where this one stops.
	var path := _walkable_prefix(start, drawn)
	if walking:
		path.push_front(join)

	# The tile the path was drawn to, not the raw click: the path floors it into a tile and the wire rounds it, so
	# every click in the upper half of a tile named the neighbour as the destination. The server then saw a leg that
	# stopped one short of its goal, planned its own over it, and the client - not recognising that answer as its own
	# click - waited it out and snapped back.
	var waypoints: Array[Vector3] = [TileSpace.world_to_tile(destination)]
	var msg = MoveEntityCMSG.new()
	msg.EntityId = owned_entity.entity_id
	msg.Waypoints = waypoints
	msg.FirstLeg = path
	_socket.SendMessage(msg)

	# Walk it now rather than a round trip from now. Waiting for the server's own PathComponentSMSG before
	# moving put the whole round trip between the click and the first step, which is what made movement feel
	# unresponsive however well the interpolation behaved. The server walks these steps as sent when they are
	# valid - see Entity.predict_path for what happens when it disagrees, or does not answer.
	if not path.is_empty():
		owned_entity.predict_path(path)


## The steps of [param path] the server would take from [param start], stopping before the first it would refuse -
## the same cut its ClientLeg makes. Each step lands on the floor the server would put it on; where the terrain is
## not streamed the step is taken on trust, as the server takes it.
func _walkable_prefix(start: Vector3, path: Array[Vector3]) -> Array[Vector3]:
	if chunk_stream == null:
		return path

	var walkable: Array[Vector3] = []
	var from := start
	for step in path:
		var landing: float = chunk_stream.StepLanding(from.x, from.y, from.z, step.x, step.z)
		if is_nan(landing):
			break
		var landed := Vector3(step.x, roundf(landing) if is_finite(landing) else step.y, step.z)
		walkable.append(landed)
		from = landed

	return walkable


## Sends one of the player's own entities through [param waypoints], however far: the server plans the way and
## keeps walking it while the player looks elsewhere. [param append] adds them to the journey under way;
## [param journey_name] and [param route_key] say which saved route it follows, if any.
func send_on_journey(
	entity_id: int, waypoints: Array[Vector3], append: bool = false, journey_name: String = "", route_key: String = ""
) -> void:
	assert(is_ready_to_send())

	var msg = MoveEntityCMSG.new()
	msg.EntityId = entity_id
	msg.Waypoints = waypoints
	msg.Append = append
	msg.Name = journey_name
	msg.RouteKey = route_key
	_socket.SendMessage(msg)


func notebook_list(collection: String) -> void:
	assert(is_ready_to_send())
	var msg = NotebookListCMSG.new()
	msg.Collection = collection
	_socket.SendMessage(msg)


## An empty [param key] lets the server pick one. A [param base_revision] of -1 lets the last write win.
func notebook_put(collection: String, key: String, json: String, base_revision: int = -1) -> void:
	assert(is_ready_to_send())
	var msg = NotebookPutCMSG.new()
	msg.Collection = collection
	msg.Key = key
	msg.Json = json
	msg.BaseRevision = base_revision
	_socket.SendMessage(msg)


func notebook_delete(collection: String, key: String, base_revision: int = -1) -> void:
	assert(is_ready_to_send())
	var msg = NotebookDeleteCMSG.new()
	msg.Collection = collection
	msg.Key = key
	msg.BaseRevision = base_revision
	_socket.SendMessage(msg)


## [param args] carries whatever a scripted item gathered first - a placement position, a facing. Null for
## the ordinary case, where using the item is the whole request. Build one with ScriptArgsCls.new() and the
## keys in ScriptArgKeys.
func use_item(player_item_id: int, args = null) -> void:
	assert(is_ready_to_send())
	var msg = UseItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Args = args
	_socket.SendMessage(msg)


## [param player_item_id] names the held pile or copy to drop from, as InventoryItem.player_item_id does.
func drop_item(player_item_id: int, amount: int) -> void:
	assert(is_ready_to_send())
	var msg = DropItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	_socket.SendMessage(msg)


## Hands a held item from one of the player's own entities to another standing next to it - the master and
## its bestias, any way round. [param player_item_id] names the item in [param from_entity_id]'s bag. The
## server may refuse (out of reach, too heavy) with an OperationError; both bags arrive fresh either way,
## so nothing is applied locally.
func transfer_item(from_entity_id: int, to_entity_id: int, player_item_id: int, amount: int) -> void:
	assert(is_ready_to_send())
	var msg = TransferItemCMSG.new()
	msg.FromEntityId = from_entity_id
	msg.ToEntityId = to_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	_socket.SendMessage(msg)


func loot_item(entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = LootItemCMSG.new()
	msg.EntityId = entity_id
	_socket.SendMessage(msg)


## Asks the server to take a static prop (a mana crystal, an aetherite shard) straight into the
## inventory. [param entity_id] comes off a ChunkStaticEntitiesSMSG entry and is only valid while the
## client holds that chunk - a stale one is simply refused, so there is nothing to check here.
##
## The server may refuse (out of range, already taken, not a collectible kind) with an OperationError.
## Nothing is applied locally either way: the prop disappears when StaticEntityRemovedSMSG arrives.
func collect_prop(entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CollectPropCMSG.new()
	msg.EntityId = entity_id
	_socket.SendMessage(msg)


## Casts the active master's fishing line onto [param target], a water tile whose height is the water's top.
## A refusal comes back as an OperationError; the bobber arrives as a FishingComponentSMSG.
func cast_line(target: Vector3) -> void:
	assert(is_ready_to_send())
	var msg = CastLineCMSG.new()
	msg.Target = target
	_socket.SendMessage(msg)


## Pulls the fishing line in. A catch arrives as an inventory gain.
func strike_line() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(StrikeLineCMSG.new())


## Digs at a ground tile with the tool in the right hand. The server keeps going while a cache lies below.
func dig(tile: Vector3) -> void:
	assert(is_ready_to_send())
	var msg = DigCMSG.new()
	msg.Position = tile
	_socket.SendMessage(msg)


## Clicking on something in the world. What it means is decided by the server from what the target is, so
## this one call covers starting to build, stopping again, and whatever a prop offers later.
##
## [param args] carries anything the interaction needed the player to choose first - see ScriptArgKeys.
func interact_entity(entity_id: int, args = null) -> void:
	assert(is_ready_to_send())
	var msg = InteractEntityCMSG.new()
	msg.EntityId = entity_id
	msg.Args = args
	_socket.SendMessage(msg)


## Asks the server to wear a held item. [param slot] is an EquipmentSlot ordinal (see
## Game/Item/equipment_slot.gd). [param player_item_id] names the held copy, as InventoryItem.player_item_id
## does. The server may refuse: it answers with an OperationError plus a fresh EquipmentComponentSMSG, so
## never assume success locally.
func equip_item(player_item_id: int, slot: int) -> void:
	assert(is_ready_to_send())
	var msg = EquipItemCMSG.new()
	msg.PlayerItemId = player_item_id
	msg.Slot = slot
	_socket.SendMessage(msg)


func unequip_item(slot: int) -> void:
	assert(is_ready_to_send())
	var msg = UnequipItemCMSG.new()
	msg.Slot = slot
	_socket.SendMessage(msg)


## Points the quiver at [param item_ids], shot in this order. The server answers with a fresh
## EquipmentComponentSMSG either way.
func set_quiver(item_ids: Array[int]) -> void:
	assert(is_ready_to_send())
	var msg = SetQuiverCMSG.new()
	for item_id in item_ids:
		msg.ItemIds.append(item_id)
	_socket.SendMessage(msg)


## Asks the server to perform one recipe. [param target_unique_id] names the held item instance to work on
## and is 0 for a recipe that makes something instead.
##
## The server may refuse (materials short, station gone, already crafting) with an OperationError, and a
## craft that starts can still fail when it resolves - nothing is applied locally either way. Progress
## arrives as a CastingComponentSMSG, which is deliberately the same bar a spell cast uses.
## [param amount] crafts follow one another until the materials run out; only a producing recipe repeats.
func craft_item(recipe_id: int, target_unique_id: int = 0, amount: int = 1) -> void:
	assert(is_ready_to_send())
	var msg = CraftItemCMSG.new()
	msg.RecipeId = recipe_id
	msg.TargetUniqueId = target_unique_id
	msg.Amount = amount
	_socket.SendMessage(msg)


## Opens the crafting window where the player stands. [param skill_id] is shown first, and 0 picks none.
## [param structure_id] keeps a window that is open at a station there. The answer arrives as
## [signal craftable_recipes_received].
func open_crafting(skill_id: int = 0, structure_id: int = 0) -> void:
	assert(is_ready_to_send())
	var msg = OpenCraftingCMSG.new()
	msg.SkillId = skill_id
	msg.StructureId = structure_id
	_socket.SendMessage(msg)


## Tries a mix against the blueprints of [param skill_id]. [param materials] maps a held pile's player_item_id to
## the amount to use. The materials are always spent; the answer arrives as [signal discovery_result_received].
func discover_recipe(skill_id: int, materials: Dictionary) -> void:
	assert(is_ready_to_send())
	var msg = DiscoverRecipeCMSG.new()
	msg.SkillId = skill_id
	msg.PlayerItemIds = PackedInt64Array(materials.keys())
	msg.Amounts = PackedInt32Array(materials.values())
	_socket.SendMessage(msg)


## Puts a log on the campfire [param structure_id]. The answer is the crafting window again, with the new burn time.
func add_wood(structure_id: int) -> void:
	assert(is_ready_to_send())
	var msg = AddWoodCMSG.new()
	msg.StructureId = structure_id
	_socket.SendMessage(msg)


## Queues [param amount] of [param recipe_id] at the station [param structure_id]. The ingredients move into the
## station at once; the answer is [signal station_state_received].
func queue_craft(structure_id: int, recipe_id: int, amount: int) -> void:
	assert(is_ready_to_send())
	var msg = QueueCraftCMSG.new()
	msg.StructureId = structure_id
	msg.RecipeId = recipe_id
	msg.Amount = amount
	_socket.SendMessage(msg)


## Takes entry [param index] off the queue of [param structure_id]; its unused ingredients come back.
func cancel_queue_entry(structure_id: int, index: int) -> void:
	assert(is_ready_to_send())
	var msg = CancelQueueEntryCMSG.new()
	msg.StructureId = structure_id
	msg.Index = index
	_socket.SendMessage(msg)


## Sets [param worker_entity_id], one of the player's bestias, to work the station [param structure_id]; 0 sets the
## master. A bestia keeps working while the master is logged out.
func set_station_worker(structure_id: int, worker_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SetStationWorkerCMSG.new()
	msg.StructureId = structure_id
	msg.WorkerEntityId = worker_entity_id
	_socket.SendMessage(msg)


## Lets the first idle bestia with the Craft job take the station [param structure_id].
func set_station_any_free_crafter(structure_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SetStationWorkerCMSG.new()
	msg.StructureId = structure_id
	msg.AnyFreeCrafter = true
	_socket.SendMessage(msg)


## Abandons the craft in progress. Nothing is refunded because nothing has been spent yet.
func cancel_craft() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(CancelCraftCMSG.new())


## Asks the player behind [param target_entity_id] to trade. Refused with an OperationError when they are
## out of reach, already trading, or not somebody who can trade yet.
func request_trade(target_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RequestTradeCMSG.new()
	msg.TargetEntityId = target_entity_id
	_socket.SendMessage(msg)


## Asks the server to deal with [param target_entity_id]. What that means is the server's decision -
## talking to a townsperson today. Answered with a ConversationSMSG, or with nothing at all when the
## target is not somebody who can be dealt with.
func interact(target_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = InteractCMSG.new()
	msg.EntityId = target_entity_id
	_socket.SendMessage(msg)


## Picks one of the options a ConversationSMSG offered. Send the option's TopicId, never its position -
## the server keeps no conversation and cannot resolve "the second one".
func answer_conversation(target_entity_id: int, topic_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ConversationChoiceCMSG.new()
	msg.EntityId = target_entity_id
	msg.TopicId = topic_id
	_socket.SendMessage(msg)


## Answers the prompt a TradeRequestSMSG raised.
func answer_trade_request(trade_id: int, accept: bool) -> void:
	assert(is_ready_to_send())
	var msg = AnswerTradeRequestCMSG.new()
	msg.TradeId = trade_id
	msg.Accept = accept
	_socket.SendMessage(msg)


## Puts an item into our side of the trade. Nothing is applied locally: the answering TradeStateSMSG is what
## draws it, which is also how a refusal corrects itself.
## [param player_item_id] names the held pile or copy, as InventoryItem.player_item_id does.
func offer_trade_item(trade_id: int, player_item_id: int, amount: int) -> void:
	assert(is_ready_to_send())
	var msg = OfferTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	_socket.SendMessage(msg)


## Puts one of our party bestias into our side of the trade, through the same message as an item. Without
## [param accept_carried_items] a bestia that carries or wears items is refused with
## TRADE_BESTIA_CARRIES_ITEMS, so the player can be asked first.
func offer_trade_bestia(trade_id: int, entity_id: int, accept_carried_items: bool) -> void:
	assert(is_ready_to_send())
	var msg = OfferTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.BestiaEntityId = entity_id
	msg.AcceptCarriedItems = accept_carried_items
	_socket.SendMessage(msg)


## Takes one of our bestias back out of our offer.
func retract_trade_bestia(trade_id: int, player_bestia_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RetractTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.PlayerBestiaId = player_bestia_id
	_socket.SendMessage(msg)


## Takes one line back out of our own offer. [param offer_slot_id] is the id the server gave that line, not
## an item id - two lines of the same item are separate offers.
func retract_trade_item(trade_id: int, offer_slot_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RetractTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.OfferSlotId = offer_slot_id
	_socket.SendMessage(msg)


## Asks [param merchant_entity_id] what they have. Answered by a ShopOfferSMSG, or by an OperationError when
## there is no settlement underfoot, the merchant keeps no shop, or they are too far off to speak to.
##
## The merchant chooses whose counter, never whose prices: those are the town we are standing in.
func open_shop(merchant_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = OpenShopCMSG.new()
	msg.MerchantEntityId = merchant_entity_id
	_socket.SendMessage(msg)


## Trades a whole basket of ShopLines as one. Nothing is applied locally - the answering ShopOfferSMSG
## redraws the counter, which is also how a refusal corrects itself.
##
## [param expected_balance] is the balance of the last ShopQuoteSMSG: positive when the town pays us. The
## server refuses a trade that would come out worse, so we never pay more than we were shown.
func shop_trade(merchant_entity_id: int, lines: Array[ShopLine], expected_balance: int) -> void:
	assert(is_ready_to_send())
	var msg = ShopTradeCMSG.new()
	msg.MerchantEntityId = merchant_entity_id
	msg.Lines.assign(lines)
	msg.ExpectedBalance = expected_balance
	_socket.SendMessage(msg)


## Asks what a basket of ShopLines would come to. Answered by a ShopQuoteSMSG.
func shop_quote(merchant_entity_id: int, lines: Array[ShopLine]) -> void:
	assert(is_ready_to_send())
	var msg = ShopQuoteCMSG.new()
	msg.MerchantEntityId = merchant_entity_id
	msg.Lines.assign(lines)
	_socket.SendMessage(msg)


## Asks one page of the market at [param house_entity_id]. Answered by an AuctionListingsSMSG. With
## [param with_essence], only goods holding an essence of [param essence_bestia_ids] (empty: any species) in
## [param essence_tier] (empty: any gem).
func search_auctions(
	house_entity_id: int, category: int, min_level: int, max_level: int, item_ids: Array[int], mine: bool, page: int,
	with_essence := false, essence_bestia_ids: Array[int] = [], essence_tier := ""
) -> void:
	assert(is_ready_to_send())
	var msg = SearchAuctionsCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.Category = category
	msg.MinLevel = min_level
	msg.MaxLevel = max_level
	msg.ItemIds = item_ids
	msg.Mine = mine
	msg.Page = page
	msg.WithEssence = with_essence
	msg.EssenceBestiaIds = essence_bestia_ids
	msg.EssenceTier = essence_tier
	_socket.SendMessage(msg)


## Buys a whole listing. Answered by an AuctionPurchasedSMSG, or an OperationError when somebody was faster.
func buy_auction_listing(house_entity_id: int, listing_id: int) -> void:
	assert(is_ready_to_send())
	var msg = BuyAuctionListingCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	_socket.SendMessage(msg)


## Puts [param amount] of a held pile on the seller's own stall for [param price] coins the lot. Answered by a
## StreetStallSMSG, or an OperationError when the stall is full.
func list_on_stall(stall_entity_id: int, player_item_id: int, amount: int, price: int) -> void:
	assert(is_ready_to_send())
	var msg = StallListCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	msg.Price = price
	_socket.SendMessage(msg)


func unlist_from_stall(stall_entity_id: int, listing_id: int) -> void:
	assert(is_ready_to_send())
	var msg = StallUnlistCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.ListingId = listing_id
	_socket.SendMessage(msg)


## Buys a whole offer. Answered by a StreetStallSMSG, or an OperationError when somebody was faster.
func buy_from_stall(stall_entity_id: int, listing_id: int) -> void:
	assert(is_ready_to_send())
	var msg = StallBuyCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.ListingId = listing_id
	_socket.SendMessage(msg)


## Puts [param amount] of a held pile up for the whole lot: at a fixed [param price] when [param days] is 0, else as
## an auction of that many days starting at [param price]. Answered by the seller's listings.
func list_auction_item(
	house_entity_id: int, player_item_id: int, amount: int, price: int, days: int = 0, buyout: int = 0
) -> void:
	assert(is_ready_to_send())
	var msg = ListAuctionItemCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	msg.Price = price
	msg.DurationDays = days
	msg.Buyout = buyout
	_socket.SendMessage(msg)


## Bids [param amount] on an auction. Answered by the refreshed board, or an OperationError.
func bid_auction(house_entity_id: int, listing_id: int, amount: int) -> void:
	assert(is_ready_to_send())
	var msg = BidAuctionCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	msg.Amount = amount
	_socket.SendMessage(msg)


func cancel_auction_listing(house_entity_id: int, listing_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CancelAuctionListingCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	_socket.SendMessage(msg)


## The owner's requests at their own house. Each is answered by the house window again.
func set_auction_fee(house_entity_id: int, percent: int) -> void:
	assert(is_ready_to_send())
	var msg = SetAuctionFeeCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.Percent = percent
	_socket.SendMessage(msg)


func collect_auction_till(house_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CollectAuctionTillCMSG.new()
	msg.HouseEntityId = house_entity_id
	_socket.SendMessage(msg)


func tear_down_auction_house(house_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = TearDownAuctionHouseCMSG.new()
	msg.HouseEntityId = house_entity_id
	_socket.SendMessage(msg)


func answer_trade_agreement(offer_id: int, accept: bool) -> void:
	assert(is_ready_to_send())
	var msg = AnswerTradeAgreementCMSG.new()
	msg.OfferId = offer_id
	msg.Accept = accept
	_socket.SendMessage(msg)


func cut_trade_link(house_entity_id: int, partner_master_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CutTradeLinkCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.PartnerMasterId = partner_master_id
	_socket.SendMessage(msg)


## Asks for everything bought or won that waits at a linked house. Answered by a PickupsSMSG.
func request_pickups() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestPickupsCMSG.new())


func collect_pickup(pickup_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CollectPickupCMSG.new()
	msg.PickupId = pickup_id
	_socket.SendMessage(msg)


func post_pickup(pickup_id: int) -> void:
	assert(is_ready_to_send())
	var msg = PostPickupCMSG.new()
	msg.PickupId = pickup_id
	_socket.SendMessage(msg)


## Names the town the next Founder cast plants. Answered by a SettlementPlannedSMSG or an OperationError.
func plan_settlement(town_name: String) -> void:
	assert(is_ready_to_send())
	var msg = PlanSettlementCMSG.new()
	msg.Name = town_name
	_socket.SendMessage(msg)


func tear_down_settlement(sign_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = TearDownSettlementCMSG.new()
	msg.SignEntityId = sign_entity_id
	_socket.SendMessage(msg)


## Offers the town of the sign to a master standing nearby.
func offer_settlement(sign_entity_id: int, master_name: String) -> void:
	assert(is_ready_to_send())
	var msg = OfferSettlementCMSG.new()
	msg.SignEntityId = sign_entity_id
	msg.MasterName = master_name
	_socket.SendMessage(msg)


func answer_settlement_offer(settlement_id: int, accept: bool) -> void:
	assert(is_ready_to_send())
	var msg = AnswerSettlementOfferCMSG.new()
	msg.SettlementId = settlement_id
	msg.Accept = accept
	_socket.SendMessage(msg)


## Starts or stops repairing [param entity_id]. A refusal comes back as an OperationError.
func repair_structure(entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RepairStructureCMSG.new()
	msg.EntityId = entity_id
	_socket.SendMessage(msg)


## Asks which attack each spell scroll holds. Answered by a SpellScrollsSMSG.
func request_spell_scrolls(unique_ids: Array[int]) -> void:
	assert(is_ready_to_send())
	var msg = SpellScrollsCMSG.new()
	msg.UniqueIds.assign(unique_ids)
	_socket.SendMessage(msg)


## Asks what Spell Inscription could copy off the master's bestias. Answered by an InscriptionOptionsSMSG.
func request_inscription_options() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(InscriptionOptionsCMSG.new())


## Asks for the played master's own Spell Bindings. Answered by a SpellBindingsSMSG.
func request_spell_bindings() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(SpellBindingsCMSG.new())


## Sends a letter by pigeon. Answered by a LetterSentSMSG, or an OperationError when it cannot go.
func send_letter(recipient_name: String, subject: String, body: String) -> void:
	assert(is_ready_to_send())
	var msg = SendLetterCMSG.new()
	msg.RecipientName = recipient_name
	msg.Subject = subject
	msg.Body = body
	_socket.SendMessage(msg)


## Asks for the played master's mailbox. Answered by a LettersSMSG.
func request_letters() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestLettersCMSG.new())


func read_letter(letter_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ReadLetterCMSG.new()
	msg.LetterId = letter_id
	_socket.SendMessage(msg)


## Drops an accepted quest, or clears one that ended. Answered by a QuestUpdatedSMSG.
func abandon_quest(quest_id: int) -> void:
	assert(is_ready_to_send())
	var msg = AbandonQuestCMSG.new()
	msg.QuestId = quest_id
	_socket.SendMessage(msg)


## Picks one choice at the decide step of a quest. The pick is final. Answered by a QuestUpdatedSMSG.
func decide_quest(quest_id: int, choice_id: String) -> void:
	assert(is_ready_to_send())
	var msg = DecideQuestCMSG.new()
	msg.QuestId = quest_id
	msg.ChoiceId = choice_id
	_socket.SendMessage(msg)


## Throws a letter away. Answered by a LettersSMSG.
func delete_letter(letter_id: int) -> void:
	assert(is_ready_to_send())
	var msg = DeleteLetterCMSG.new()
	msg.LetterId = letter_id
	_socket.SendMessage(msg)


## Answered by a PostOfficeOpenSMSG that names the new home office.
## Pays in toward the office's next level and works on it, or stops. Answered by a PostOfficeOpenSMSG.
func upgrade_office(postmaster_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = UpgradeOfficeCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	_socket.SendMessage(msg)


func set_home_post_office(postmaster_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SetHomePostOfficeCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	_socket.SendMessage(msg)


## Sends the pair to the farm with one Nesting Bundle. Answered by a BreedingFarmSMSG, or an OperationError.
func start_breeding(structure_id: int, mother_entity_id: int, father_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = StartBreedingCMSG.new()
	msg.StructureId = structure_id
	msg.MotherEntityId = mother_entity_id
	msg.FatherEntityId = father_entity_id
	_socket.SendMessage(msg)


func release_breeding_pair(structure_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ReleaseBreedingPairCMSG.new()
	msg.StructureId = structure_id
	_socket.SendMessage(msg)


## From a Breeding Farm. An Incubator's egg comes out through [method device_take_input].
func take_egg(structure_id: int) -> void:
	assert(is_ready_to_send())
	var msg = TakeEggCMSG.new()
	msg.StructureId = structure_id
	_socket.SendMessage(msg)


## Puts [param amount] of [param item_id] from the master's bag into [param input] of their device, or the one
## instance [param unique_id] when it is not 0. Answered by a DeviceStateSMSG.
func device_load(structure_id: int, input: int, item_id: int, amount: int, unique_id: int = 0) -> void:
	assert(is_ready_to_send())
	var msg = DeviceLoadCMSG.new()
	msg.StructureId = structure_id
	msg.Input = input
	msg.ItemId = item_id
	msg.Amount = amount
	msg.UniqueId = unique_id
	_socket.SendMessage(msg)


## One stack of a device's output into the master's bag, or every stack that fits when [param stack] is -1.
func device_take_output(structure_id: int, stack: int = -1) -> void:
	assert(is_ready_to_send())
	var msg = DeviceTakeCMSG.new()
	msg.StructureId = structure_id
	msg.AllOutput = stack < 0
	msg.Output = stack
	_socket.SendMessage(msg)


## What is in [param input] of a device back into the master's bag, if the device lets it go.
func device_take_input(structure_id: int, input: int) -> void:
	assert(is_ready_to_send())
	var msg = DeviceTakeCMSG.new()
	msg.StructureId = structure_id
	msg.Input = input
	_socket.SendMessage(msg)


## Answered by a BestiaEggSMSG.
func inspect_egg(unique_id: int) -> void:
	assert(is_ready_to_send())
	var msg = InspectEggCMSG.new()
	msg.UniqueId = unique_id
	_socket.SendMessage(msg)


## Weighs a parcel. Answered by a ParcelQuoteSMSG, or an OperationError when it cannot go.
func quote_parcel(
	postmaster_entity_id: int, recipient_name: String, player_item_ids: Array[int], amounts: Array[int], gold: int
) -> void:
	assert(is_ready_to_send())
	var msg = QuoteParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.RecipientName = recipient_name
	msg.PlayerItemIds.assign(player_item_ids)
	msg.Amounts.assign(amounts)
	msg.Gold = gold
	_socket.SendMessage(msg)


## Answered by a ParcelSentSMSG, or an OperationError when it cannot go.
func send_parcel(
	postmaster_entity_id: int,
	recipient_name: String,
	player_item_ids: Array[int],
	amounts: Array[int],
	coach_only: bool,
	gold: int,
	cod_price: int,
) -> void:
	assert(is_ready_to_send())
	var msg = SendParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.RecipientName = recipient_name
	msg.PlayerItemIds.assign(player_item_ids)
	msg.Amounts.assign(amounts)
	msg.CoachOnly = coach_only
	msg.Gold = gold
	msg.CodPrice = cod_price
	_socket.SendMessage(msg)


## Takes the lines [param slot_ids] of a parcel, or all of them, as far as the bag allows. Answered by a ParcelsSMSG.
func collect_parcel(postmaster_entity_id: int, parcel_id: int, slot_ids: Array[int] = []) -> void:
	assert(is_ready_to_send())
	var msg = CollectParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	msg.SlotIds.assign(slot_ids)
	_socket.SendMessage(msg)


## Puts parcels for one office into a sealed mail sack. Answered by a RouteBoardSMSG, or an OperationError.
func take_parcels(postmaster_entity_id: int, parcel_ids: Array[int]) -> void:
	assert(is_ready_to_send())
	var msg = TakeParcelsCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelIds.assign(parcel_ids)
	_socket.SendMessage(msg)


## Answered by a ParcelsSMSG.
func refuse_parcel(postmaster_entity_id: int, parcel_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RefuseParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	_socket.SendMessage(msg)


## Without [param confirm] answered by a ParcelQuoteSMSG naming the parcel; with it by a ParcelsSMSG.
func forward_parcel(postmaster_entity_id: int, parcel_id: int, confirm: bool) -> void:
	assert(is_ready_to_send())
	var msg = ForwardParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	msg.Confirm = confirm
	_socket.SendMessage(msg)


## Locks or unlocks our side. Any change to either offer clears both locks again.
func set_trade_lock(trade_id: int, locked: bool) -> void:
	assert(is_ready_to_send())
	var msg = SetTradeLockCMSG.new()
	msg.TradeId = trade_id
	msg.Locked = locked
	_socket.SendMessage(msg)


## The final commitment. Accepted only once both sides are locked; the exchange runs on the second one.
func confirm_trade(trade_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ConfirmTradeCMSG.new()
	msg.TradeId = trade_id
	_socket.SendMessage(msg)


## Calls the trade off. Allowed from either side up until the second confirmation.
func cancel_trade(trade_id: int) -> void:
	assert(is_ready_to_send())
	var msg = CancelTradeCMSG.new()
	msg.TradeId = trade_id
	_socket.SendMessage(msg)


## Asks for our party's roster; answered with a PartyInfoSMSG, an empty one when we are in no party.
func request_party_info() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestPartyInfoCMSG.new())


## Founds a party with us as its owner. Answered with the roster, or an OperationError for a bad name.
func create_party(party_name: String) -> void:
	assert(is_ready_to_send())
	var msg = CreatePartyCMSG.new()
	msg.PartyName = party_name
	_socket.SendMessage(msg)


## Invites the master named [param master_name]. We are told it went out with OperationSuccess.
func invite_to_party(master_name: String) -> void:
	assert(is_ready_to_send())
	var msg = RequestPartyInvitationCMSG.new()
	msg.InvitedMasterName = master_name
	_socket.SendMessage(msg)


## Answers the prompt a PartyInvitationSMSG raised.
func answer_party_invite(invitation_id: int, accept: bool) -> void:
	assert(is_ready_to_send())
	var msg = AcceptPartyInviteCMSG.new() if accept else DeclinePartyInviteCMSG.new()
	msg.InvitationId = invitation_id
	_socket.SendMessage(msg)


## Leaves our party. The owner leaving disbands it, since there is no ownership transfer.
func leave_party() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(LeavePartyCMSG.new())


## The owner removes the member playing [param master_id] from the party.
func kick_party_member(master_id: int) -> void:
	assert(is_ready_to_send())
	var msg = RemovePartyMemberCMSG.new()
	msg.MemberMasterId = master_id
	_socket.SendMessage(msg)


## The owner picks Even share or Each take. Nothing is applied locally: the roster that answers it is.
func set_party_exp_share(even_share: bool) -> void:
	assert(is_ready_to_send())
	var msg = SetPartyExpShareCMSG.new()
	msg.EvenShare = even_share
	_socket.SendMessage(msg)


## The owner picks Take turns or Party share. Nothing is applied locally: the roster that answers it is.
func set_party_loot_share(take_turns: bool) -> void:
	assert(is_ready_to_send())
	var msg = SetPartyLootShareCMSG.new()
	msg.TakeTurns = take_turns
	_socket.SendMessage(msg)


## Asks for our guild; answered with a GuildInfoSMSG, an empty one when we are in no guild.
func request_guild_info() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestGuildInfoCMSG.new())


## Asks for the selected master's Bestia Compendium; answered with a CompendiumSMSG.
func request_compendium() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestCompendiumCMSG.new())


## Opens the bestia storage with the Bestia Ledger; answered with a BestiaStorageSMSG.
func open_bestia_storage() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(OpenBestiaStorageCMSG.new())


func open_card_album(album_player_item_id: int) -> void:
	assert(is_ready_to_send())
	var msg = OpenCardAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	_socket.SendMessage(msg)


func put_cards_in_album(album_player_item_id: int, card_player_item_ids: Array[int]) -> void:
	assert(is_ready_to_send())
	var msg = PutCardsInAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	msg.CardPlayerItemIds = card_player_item_ids
	_socket.SendMessage(msg)


func take_cards_from_album(album_player_item_id: int, card_unique_ids: Array[int]) -> void:
	assert(is_ready_to_send())
	var msg = TakeCardsFromAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	msg.CardUniqueIds = card_unique_ids
	_socket.SendMessage(msg)


## Answered with a CardDecksSMSG.
func get_card_decks() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(GetCardDecksCMSG.new())


## Saves a deck by its copies per rules card id; [param deck_id] 0 makes a new one. Answered with a CardDecksSMSG.
func save_card_deck(deck_id: int, deck_name: String, cards: Dictionary[int, int]) -> void:
	assert(is_ready_to_send())
	var msg = SaveCardDeckCMSG.new()
	msg.DeckId = deck_id
	msg.Name = deck_name
	msg.Cards = cards
	_socket.SendMessage(msg)


func delete_card_deck(deck_id: int) -> void:
	assert(is_ready_to_send())
	var msg = DeleteCardDeckCMSG.new()
	msg.DeckId = deck_id
	_socket.SendMessage(msg)


## Answered with a CardMatchChallengeSMSG to the target, or an operation error.
func challenge_card_match(target_entity_id: int, deck_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ChallengeCardMatchCMSG.new()
	msg.TargetEntityId = target_entity_id
	msg.DeckId = deck_id
	_socket.SendMessage(msg)


## An accept is answered with the first CardMatchViewSMSG; a decline with nothing.
func answer_card_match(match_id: int, accept: bool, deck_id: int) -> void:
	assert(is_ready_to_send())
	var msg = AnswerCardMatchCMSG.new()
	msg.MatchId = match_id
	msg.Accept = accept
	msg.DeckId = deck_id
	_socket.SendMessage(msg)


## A blank move of [param kind] in a card match, for the caller to fill in and pass to [method send_card_action].
func card_action(match_id: int, kind: String) -> Object:
	var action = CardMatchActionCMSG.new()
	action.MatchId = match_id
	action.Kind = kind
	return action


## Answered with a CardMatchViewSMSG.
func send_card_action(action: Object) -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(action)


## Brings a stored bestia into a free active slot, next to the master.
func summon_stored_bestia(player_bestia_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SummonStoredBestiaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	_socket.SendMessage(msg)


## Puts the active bestia [param active_entity_id] into storage and the stored one where it stood.
func swap_stored_bestia(stored_player_bestia_id: int, active_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SwapStoredBestiaCMSG.new()
	msg.StoredPlayerBestiaId = stored_player_bestia_id
	msg.ActiveEntityId = active_entity_id
	_socket.SendMessage(msg)


## Gives up a stored bestia for good.
func release_stored_bestia(player_bestia_id: int) -> void:
	assert(is_ready_to_send())
	var msg = ReleaseStoredBestiaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	_socket.SendMessage(msg)


## Makes the inn at [param counter_entity_id] the master's save point; answered with a fresh InnSMSG.
func set_inn_save_point(counter_entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SetInnSavePointCMSG.new()
	msg.CounterEntityId = counter_entity_id
	_socket.SendMessage(msg)


## Pays the inn to tend every bestia, at no more than [param expected_price].
func tend_bestias(counter_entity_id: int, expected_price: int) -> void:
	assert(is_ready_to_send())
	var msg = TendBestiasCMSG.new()
	msg.CounterEntityId = counter_entity_id
	msg.ExpectedPrice = expected_price
	_socket.SendMessage(msg)


## Founds a guild named [param guild_name], spending a Founder's Seal from the master's bag.
func create_guild(guild_name: String) -> void:
	assert(is_ready_to_send())
	var msg = CreateGuildCMSG.new()
	msg.Name = guild_name
	_socket.SendMessage(msg)


func invite_to_guild(master_name: String) -> void:
	assert(is_ready_to_send())
	var msg = InviteToGuildCMSG.new()
	msg.MasterName = master_name
	_socket.SendMessage(msg)


## Answers the prompt a GuildInvitationSMSG raised.
func answer_guild_invite(invitation_id: int, accept: bool) -> void:
	assert(is_ready_to_send())
	var msg = AnswerGuildInviteCMSG.new()
	msg.InvitationId = invitation_id
	msg.Accept = accept
	_socket.SendMessage(msg)


func leave_guild() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(LeaveGuildCMSG.new())


## Kicks and expels [param master_id]; it cannot be invited again until [method lift_guild_expulsion].
func kick_guild_member(master_id: int, reason: String) -> void:
	assert(is_ready_to_send())
	var msg = KickGuildMemberCMSG.new()
	msg.MasterId = master_id
	msg.Reason = reason
	_socket.SendMessage(msg)


func lift_guild_expulsion(master_id: int) -> void:
	assert(is_ready_to_send())
	var msg = LiftGuildExpulsionCMSG.new()
	msg.MasterId = master_id
	_socket.SendMessage(msg)


## The leader hands the guild to [param master_id] and takes that member's rank.
func transfer_guild_leadership(master_id: int) -> void:
	assert(is_ready_to_send())
	var msg = TransferGuildLeadershipCMSG.new()
	msg.MasterId = master_id
	_socket.SendMessage(msg)


func set_guild_member_rank(master_id: int, rank_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SetGuildMemberRankCMSG.new()
	msg.MasterId = master_id
	msg.RankId = rank_id
	_socket.SendMessage(msg)


## Edits a rank, or adds one at the bottom when [param rank_id] is 0.
func save_guild_rank(rank_id: int, rank_name: String, tax_percent: int, can_invite: bool, can_kick: bool, can_manage_ranks: bool, can_use_guild_skills: bool, can_edit_motd: bool, can_deposit: bool, can_take: bool) -> void:
	assert(is_ready_to_send())
	var msg = SaveGuildRankCMSG.new()
	msg.RankId = rank_id
	msg.Name = rank_name
	msg.TaxPercent = tax_percent
	msg.CanInvite = can_invite
	msg.CanKick = can_kick
	msg.CanManageRanks = can_manage_ranks
	msg.CanUseGuildSkills = can_use_guild_skills
	msg.CanEditMotd = can_edit_motd
	msg.CanDeposit = can_deposit
	msg.CanTake = can_take
	_socket.SendMessage(msg)


func delete_guild_rank(rank_id: int) -> void:
	assert(is_ready_to_send())
	var msg = DeleteGuildRankCMSG.new()
	msg.RankId = rank_id
	_socket.SendMessage(msg)


## The leader spends a guild skill point on the guild skill [param skill_id].
func invest_guild_skill(skill_id: int) -> void:
	assert(is_ready_to_send())
	var msg = InvestGuildSkillCMSG.new()
	msg.SkillId = skill_id
	_socket.SendMessage(msg)


## Replaces the guild's message of the day; both empty clears it.
func set_guild_motd(title: String, body: String) -> void:
	assert(is_ready_to_send())
	var msg = SetGuildMotdCMSG.new()
	msg.Title = title
	msg.Body = body
	_socket.SendMessage(msg)


## Replaces the guild's emblem with [param png], a 32x32 PNG made by [EmblemPicture].
func set_guild_emblem(png: PackedByteArray) -> void:
	assert(is_ready_to_send())
	var msg = SetGuildEmblemCMSG.new()
	msg.Png = png
	_socket.SendMessage(msg)


## Asks how the master and the three Orders stand; answered with a FactionStandingSMSG.
func request_faction_standing() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestFactionStandingCMSG.new())


## Asks for the guild's newest log entries; answered with a GuildLogSMSG.
func request_guild_log() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(RequestGuildLogCMSG.new())


## The guild window's Stronghold tab: [param action] is the proto's StrongholdTabAction, [param seed_rank] the
## Stronghold to collect from. Answered with a StrongholdTabSMSG.
func stronghold_tab(action: int, seed_rank: int = 0) -> void:
	assert(is_ready_to_send())
	var msg = StrongholdTabCMSG.new()
	msg.Action = action
	msg.SeedRank = seed_rank
	_socket.SendMessage(msg)


## The leader ends the guild. [param confirm_name] is the name the player typed, compared by the server.
func disband_guild(confirm_name: String) -> void:
	assert(is_ready_to_send())
	var msg = DisbandGuildCMSG.new()
	msg.ConfirmName = confirm_name
	_socket.SendMessage(msg)


func send_chat(text: String, mode: int = 3, target_player: String = "") -> void:
	assert(is_ready_to_send())
	var msg = ChatCMSG.new()
	msg.Text = text
	msg.ChatMode = mode
	if target_player != "":
		msg.TargetPlayerName = target_player
	_socket.SendMessage(msg)


## Swings the active entity's basic attack at [param entity_id]. A basic attack carries no attack id and
## no level - it has no entry in the Attack DB at all. Casting a skill is [method activate_skill].
func send_attack_entity(entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = AttackEntityCMSG.new()
	msg.EntityId = entity_id
	_socket.SendMessage(msg)


## Asks to drive another of our own entities. Nothing changes here until [signal active_entity_received].
func select_active_entity(entity_id: int) -> void:
	assert(is_ready_to_send())
	var msg = SelectActiveEntityCMSG.new()
	msg.EntityId = entity_id
	_socket.SendMessage(msg)


## Names one of our party bestias; an empty [param bestia_name] gives it back its species' name. The new
## name comes back with OwnedBestiasSMSG and on its name tag.
func rename_bestia(entity_id: int, bestia_name: String) -> void:
	assert(is_ready_to_send())
	var msg = RenameBestiaCMSG.new()
	msg.EntityId = entity_id
	msg.Name = bestia_name
	_socket.SendMessage(msg)


func get_bestia_diary() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(GetBestiaDiaryCMSG.new())


func get_bestia_orders(player_bestia_id: int) -> void:
	assert(is_ready_to_send())
	var msg = GetBestiaOrdersCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	_socket.SendMessage(msg)


## Gives a bestia [param orders]. With a [param preset_id] it follows that preset and keeps only
## [param own_overrides] as its own numbers. Answered by a BestiaAiConfigSMSG, or an OperationError.
func set_bestia_orders(player_bestia_id: int, orders: OrderSheet, preset_id: int, own_overrides: Dictionary) -> void:
	assert(is_ready_to_send())
	var msg = SetBestiaAiConfigCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	msg.Orders = orders
	msg.PresetId = preset_id
	msg.OwnOverrides = own_overrides
	_socket.SendMessage(msg)


func get_order_book() -> void:
	assert(is_ready_to_send())
	_socket.SendMessage(GetOrderBookCMSG.new())


## Creates a preset, or with a [param preset_id] changes it for every bestia that follows it. Answered by an
## OrderBookSMSG, or an OperationError.
func save_order_preset(preset_id: int, preset_name: String, orders: OrderSheet) -> void:
	assert(is_ready_to_send())
	var msg = SaveOrderPresetCMSG.new()
	msg.PresetId = preset_id
	msg.Name = preset_name
	msg.Orders = orders
	_socket.SendMessage(msg)


func delete_order_preset(preset_id: int) -> void:
	assert(is_ready_to_send())
	var msg = DeleteOrderPresetCMSG.new()
	msg.PresetId = preset_id
	_socket.SendMessage(msg)


## Names a work area of [param radius] tiles around where the bestia stands. Answered by an OrderBookSMSG.
func save_work_area(player_bestia_id: int, area_name: String, radius: int) -> void:
	assert(is_ready_to_send())
	var msg = SaveWorkAreaCMSG.new()
	msg.PlayerBestiaId = player_bestia_id
	msg.Name = area_name
	msg.Radius = radius
	_socket.SendMessage(msg)


## Asks for an emote on the entity we control, by its AnimationKind name ("CHEER"). Seen as its Animation component.
func send_emote(kind: String) -> void:
	if not is_ready_to_send():
		return
	var msg = EmoteCMSG.new()
	msg.Kind = kind
	_socket.SendMessage(msg)


## Requests the server to create a new master (character) for the current account.
## The result arrives asynchronously via the operation_success / operation_error signals.
## [param body], [param face] and [param hair] are the proto enum values. [param spawn_point_id] is
## the id of a MasterSpawnPointCandidate from [signal master_info_received]'s SpawnPoints and is
## mandatory - there is no world-default spawn, the server refuses a request that names none.
## [param slot] is the account slot, counted from 0, the master is pinned to for good - the empty slot the
## player clicked. The server refuses one the account does not have or that already holds a master.
## [param effort_values] is the starting status value per attribute, keyed by
## StatusAttribute.field_key(). It must spend the creation budget exactly, or the server refuses the
## request - CreateNewMaster keeps its Create button disabled until it does.
func create_master(character_name: String, body: int, face: int, hair: int, hair_color: Color, skin_color: Color, spawn_point_id: int, slot: int, effort_values: Dictionary) -> void:
	assert(is_ready_to_send())
	var msg = CreateMasterCMSG.new()
	msg.Name = character_name
	msg.Body = body
	msg.Face = face
	msg.Hair = hair
	msg.HairColor = hair_color
	msg.SkinColor = skin_color
	msg.SpawnPointId = spawn_point_id
	msg.Slot = slot
	msg.Strength = effort_values.get("strength", 0)
	msg.Agility = effort_values.get("agility", 0)
	msg.Vitality = effort_values.get("vitality", 0)
	msg.Intelligence = effort_values.get("intelligence", 0)
	msg.Dexterity = effort_values.get("dexterity", 0)
	msg.Willpower = effort_values.get("willpower", 0)
	_socket.SendMessage(msg)


## Requests permanent deletion of one of the account's masters. This cannot be undone - the character,
## its bestias, its items and its skills are gone.
## [param confirmation_name] is the name the player typed into the confirmation prompt, not the name read
## back from the master data: the server compares the two and refuses the deletion if they differ, which
## is what stops a stray click from costing a character.
## The result arrives asynchronously via the operation_success / operation_error signals.
func delete_master(master_id: int, confirmation_name: String) -> void:
	assert(is_ready_to_send())
	var msg = DeleteMasterCMSG.new()
	msg.MasterId = master_id
	msg.ConfirmationName = confirmation_name
	_socket.SendMessage(msg)


## Select the bestia master given by the id
func select_bestia_master(master_info: MasterInfo) -> void:
	_enter_world(master_info, _GAME_SCENE)


func _enter_world(master_info: MasterInfo, scene_path: String) -> void:
	assert(is_ready_to_send())
	selected_master_info = master_info
	_master_entered_world = true
	var msg = SelectMasterCMSG.new()
	msg.MasterId = master_info.MasterId
	_socket.SendMessage(msg)

	# The transition first: goto_scene returns at its first await, so the watch is armed well before
	# the fade reaches black and the loading screen comes up out of it rather than over the menu.
	SceneManager.goto_scene(scene_path)
	world_load.begin()


func _on_bnet_socket_message_received(message: Object) -> void:
	if message is AuthenticationSuccess:
		# if auth successfull we are now considered fully authed and can unblock the scene
		# loader to go into the master selection screen.
		assert(_connection_state == ConnectionState.CONNECTED_NOT_AUTHED)
		_connection_state = ConnectionState.CONNECTED_AUTHED
		_http_ticket = message.HttpTicket
		# The zone closes a connection that is silent for 30 s, so an idle player must still ping.
		_ping_timer.start()
		if _reconnecting:
			# Back into the world as the same master; the scene is loaded anew, as after a master select.
			_reconnecting = false
			_enter_world(selected_master_info, _GAME_SCENE)
			return
		SceneManager.unblock_transition()
		SceneManager.hide_loading()
		if not _in_intro:
			Notices.success("Signed in.")
		authenticated.emit()
	elif message is Pong:
		_on_pong()
	elif message is WorldHoldSMSG:
		# The zone node that plays this master is away. The socket stays.
		if message.Held:
			SceneManager.show_loading("The world stands still. Waiting for the server...")
		elif _master_entered_world and not _in_intro:
			# The node is back and kept no session: the same master enters its world anew, on this socket.
			_enter_world(selected_master_info, _GAME_SCENE)
		else:
			SceneManager.hide_loading()
	elif message is MasterSMSG:
		master_info_received.emit(message)
	elif message is LogoutIntentComponentSMSG:
		# Must be checked before the generic EntitySMSG branch below, since
		# LogoutIntentSMSG is itself an EntitySMSG subtype. Removed = true is the
		# server's "logout aborted" signal, sent as the same message type re-sent once more.
		if message.Removed:
			logout_cancelled.emit()
		else:
			logout_countdown_received.emit(message.RemainingSeconds)
	elif message is EntitySMSG:
		entity_received.emit(message)
	elif message is SelfSMSG:
		account_id = message.AccountId
		# In the world again: the next drop gets its full number of attempts.
		_reconnect_attempts = 0
		self_received.emit(message)
	elif message is OwnedBestiasSMSG:
		owned_bestias_received.emit(message)
	elif message is BestiaActivitySMSG:
		bestia_activity_received.emit(message)
	elif message is BestiaNewsSMSG:
		bestia_news_received.emit(message)
	elif message is AwayReportSMSG:
		last_away_report = message
		away_report_received.emit(message)
	elif message is BestiaDiarySMSG:
		bestia_diary_received.emit(message)
	elif message is ActiveEntitySMSG:
		active_entity_received.emit(message)
	elif message is JourneyEndedSMSG:
		journey_ended.emit(message)
	elif message is NotebookSMSG:
		notebook_received.emit(message)
	elif message is NotebookChangedSMSG:
		notebook_changed.emit(message)
	elif message is TreasureShimmerSMSG:
		treasure_shimmer_received.emit(message)
	elif message is BestiaCaptureSMSG:
		bestia_capture_received.emit(message)
	elif message is ChatSMSG:
		chat_received.emit(message)
	elif message is DialogSMSG:
		dialog_received.emit(message)
	elif message is ConversationSMSG:
		conversation_received.emit(message)
	elif message is ReadableSMSG:
		readable_received.emit(message)
	elif message is AnnouncementSMSG:
		announcement_received.emit(message)
	elif message is WorldEndSMSG:
		_world_end_seen = true
		world_end_received.emit(message)
	elif message is CraftableRecipesSMSG:
		craftable_recipes_received.emit(message)
	elif message is DiscoveryResultSMSG:
		discovery_result_received.emit(message)
	elif message is StationStateSMSG:
		station_state_received.emit(message)
	elif message is StorageOpenedSMSG:
		storage_opened.emit(message)
	elif message is MaterialAxesSMSG:
		CraftAxes.store(message.AxesByItemId)
	elif message is OperationSuccess:
		operation_success.emit(message)
	elif message is OperationError:
		operation_error.emit(message)
	elif message is TradeRequestSMSG:
		trade_request_received.emit(message)
	elif message is TradeStateSMSG:
		trade_state_received.emit(message)
	elif message is ShopOfferSMSG:
		shop_offer_received.emit(message)
	elif message is ShopQuoteSMSG:
		shop_quote_received.emit(message)
	elif message is AuctionHouseOpenSMSG:
		auction_house_opened.emit(message)
	elif message is SurveyMinigameSMSG:
		survey_minigame_opened.emit(message)
	elif message is SenseMarksSMSG:
		sense_marks_received.emit(message)
	elif message is GmManaLayerSMSG:
		gm_mana_layer_received.emit(message)
	elif message is MapMarkersChangedSMSG:
		map_markers_changed.emit(message)
	elif message is FactionStandingSMSG:
		faction_standing_received.emit(message)
	elif message is TemplePriestSMSG:
		temple_priest_offered.emit(message)
	elif message is AtonementOfferSMSG:
		atonement_offered.emit(message)
	elif message is ScrySightSMSG:
		scry_sight_received.emit(message)
	elif message is MonsterSenseSMSG:
		monster_sensed.emit(message)
	elif message is AuctionListingsSMSG:
		auction_listings_received.emit(message)
	elif message is AuctionPurchasedSMSG:
		auction_purchased.emit(message)
	elif message is StreetStallSMSG:
		street_stall_received.emit(message)
	elif message is TradeAgreementOfferSMSG:
		trade_agreement_offered.emit(message)
	elif message is TradeLinkNoticeSMSG:
		trade_link_notice.emit(message)
	elif message is PickupsSMSG:
		pickups_received.emit(message)
	elif message is SettlementPlannedSMSG:
		settlement_planned.emit(message)
	elif message is SettlementSignSMSG:
		settlement_sign_opened.emit(message)
	elif message is TownWorksSMSG:
		town_works_opened.emit(message)
	elif message is SettlementOfferSMSG:
		settlement_offered.emit(message)
	elif message is EmpyritePlantOfferSMSG:
		empyrite_plant_offered.emit(message)
	elif message is StrongholdSMSG:
		stronghold_opened.emit(message)
	elif message is SettlementNoticeSMSG:
		settlement_notice.emit(message)
	elif message is SpellScrollsSMSG:
		spell_scrolls_received.emit(message)
	elif message is InscriptionOptionsSMSG:
		inscription_options_received.emit(message)
	elif message is SpellBindingsSMSG:
		spell_bindings_received.emit(message)
	elif message is LettersSMSG:
		letters_received.emit(message)
	elif message is QuestLogSMSG:
		quest_log_received.emit(message)
	elif message is QuestUpdatedSMSG:
		quest_updated.emit(message)
	elif message is BlackboardSMSG:
		blackboard_opened.emit(message)
	elif message is LetterArrivedSMSG:
		letter_arrived.emit(message)
	elif message is LetterSentSMSG:
		letter_sent.emit(message)
	elif message is PostOfficeOpenSMSG:
		post_office_opened.emit(message)
	elif message is ParcelsSMSG:
		parcels_received.emit(message)
	elif message is ParcelQuoteSMSG:
		parcel_quote_received.emit(message)
	elif message is ParcelSentSMSG:
		parcel_sent.emit(message)
	elif message is ParcelArrivedSMSG:
		parcel_arrived.emit(message)
	elif message is RouteBoardSMSG:
		route_board_received.emit(message)
	elif message is BreedingFarmSMSG:
		breeding_farm_received.emit(message)
	elif message is DeviceStateSMSG:
		device_state_received.emit(message)
	elif message is MiningShaftSMSG:
		mining_shaft_received.emit(message)
	elif message is BestiaEggSMSG:
		bestia_egg_received.emit(message)
	elif message is BestiaAiConfigSMSG:
		bestia_orders_received.emit(message)
	elif message is OrderBookSMSG:
		order_book_received.emit(message)
	elif message is PartySMSG:
		party_message_received.emit(message)
	elif message is GuildSMSG:
		guild_message_received.emit(message)
	elif message is CompendiumSMSG:
		compendium_received.emit(message)
	elif message is BestiaStorageSMSG:
		bestia_storage_received.emit(message)
	elif message is CardAlbumSMSG:
		card_album_received.emit(message)
	elif message is CardDecksSMSG:
		card_decks_received.emit(message)
	elif message is CardMatchChallengeSMSG:
		card_match_challenge_received.emit(message)
	elif message is CardMatchViewSMSG:
		card_match_view_received.emit(message)
	elif message is CardMatchEndSMSG:
		card_match_ended.emit(message)
	elif message is InnSMSG:
		inn_received.emit(message)
	elif message is MapSMSG:
		# Terrain traffic. ChunkStreamManager subscribes to MessageReceived itself, and a signal fans out to
		# every listener, so these reach this handler too and have to be ignored rather than reported.
		pass
	else:
		printerr("ConnectionManager: message was not identified and processed: %s" % message)


## Times the round trip against the ping this answers.
##
## A pong with nothing outstanding is dropped: it is either a duplicate or the answer to a ping whose send
## time a reconnect has already discarded, and timing it would report a round trip of however long the client
## has been running.
func _on_pong() -> void:
	if _ping_sent_at_ms < 0:
		return

	rtt_ms = Time.get_ticks_msec() - _ping_sent_at_ms
	_ping_sent_at_ms = -1

	var sample := float(rtt_ms)

	if latency_msec < 0.0:
		latency_msec = sample
		latency_jitter_msec = 0.0
		return

	latency_jitter_msec = lerpf(latency_jitter_msec, absf(sample - latency_msec), _LATENCY_SMOOTHING)
	latency_msec = lerpf(latency_msec, sample, _LATENCY_SMOOTHING)


func is_ready_to_send() -> bool:
	return _connection_state == ConnectionState.CONNECTED_AUTHED


## The signed-in account, from the login token's subject. Unlike [member account_id] it is known in the menus, before
## a master enters the world. Empty before a login.
func login_account_key() -> String:
	if _in_intro:
		return "intro"
	var parts := _login_token.split(".")
	if parts.size() != 3:
		return ""
	var payload := parts[1].replace("-", "+").replace("_", "/")
	payload += "=".repeat((4 - payload.length() % 4) % 4)
	var claims = JSON.parse_string(Marshalls.base64_to_utf8(payload))
	return str(claims.get("sub", "")) if claims is Dictionary else ""


## The key a master's local files are saved under. The intro has its own, so it never touches a real master's.
func current_master_key() -> String:
	if _in_intro:
		return "intro"
	if ConnectionManager.selected_master_info == null:
		return ""
	return str(ConnectionManager.selected_master_info.MasterId)


func _on_bnet_socket_connection_status_changed(status: int) -> void:
	if status == 0:
		# connection was closed, perform cleanup and inform the user.
		var was_in_world := _connection_state == ConnectionState.CONNECTED_AUTHED and not _in_intro
		_master_entered_world = false
		_connection_state = ConnectionState.DISCONNECTED
		_in_intro = false
		_ping_timer.stop()
		rtt_ms = -1
		# A measurement belongs to the connection it was taken on; the next one starts over.
		_ping_sent_at_ms = -1
		latency_msec = -1.0
		latency_jitter_msec = 0.0
		# The zone forgot this ticket the moment the socket died, so holding on to it would only let the map
		# present a credential that is already refused.
		_http_ticket = ""
		# Nothing is going to finish loading now, and the scene change below is to a menu the player has
		# to be able to use. Covers the sign-in screen too, which this same socket may have raised.
		world_load.abort()
		if _intentional_disconnect:
			# Player-initiated logout: go home quietly instead of showing "connection lost".
			_intentional_disconnect = false
			_reconnecting = false
			_reconnect_attempts = 0
			SceneManager.goto_scene("res://Menu/Main/Main.tscn")
		elif _should_reconnect(was_in_world):
			_reconnect_or_give_up()
		elif _socket.LastDisconnectReason == "PROTOCOL_MISMATCH":
			_goto_connection_lost(ConnectionError.PROTOCOL_MISMATCH)
		elif _socket.LastDisconnectReason == "WORLD_ENDED" and _world_end_seen:
			_world_end_seen = false
			world_ended.emit()
		elif _socket.LastDisconnectReason in ["WORLD_ENDED", "SERVER_NOT_READY"]:
			# The zone is restarting into a new world, or still loading one.
			goto_rebirth()
		else:
			_reconnecting = false
			_reconnect_attempts = 0
			_goto_connection_lost(ConnectionError.ZONE_CONNECTION_LOST)
	elif status == 1:
		if _connection_state == ConnectionState.DISCONNECTED:
			# we are initially connected now send auth, please handle this better.
			_connection_state = ConnectionState.CONNECTED_NOT_AUTHED
			# Authentication also carries the protocol version; the zone refuses any other.
			var auth_msg = Authentication.new(
				_login_token,
				SettingsManager.VERSION
			)
			_socket.SendMessage(auth_msg)
	elif status == 2:
		# socket tries to connect
		pass
	else:
		printerr("Unknown connection status (expected 0-2): ", status)


func _on_ping_timer_timeout() -> void:
	if _connection_state == ConnectionState.CONNECTED_AUTHED:
		_ping_sent_at_ms = Time.get_ticks_msec()
		_socket.SendMessage(Ping.new())
