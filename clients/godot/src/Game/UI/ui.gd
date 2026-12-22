extends Control

## The inn window opened or closed. The music plays the inn's song while it is open.
signal inn_window_toggled(is_open: bool)

@onready var _inventory_win: WidgetWindow = $InventoryWin
@onready var _skills: WidgetWindow = $SkillsWin
@onready var _character_win: WidgetWindow = $CharacterWin
@onready var _crafting_win: WidgetWindow = $CraftingWin
@onready var _trade_win: WidgetWindow = $TradeWin
@onready var _shop_win: WidgetWindow = $ShopWin
@onready var _party_win: WidgetWindow = $PartyWin
@onready var _guild_win: WidgetWindow = $GuildWin
@onready var _compendium_win: WidgetWindow = $CompendiumWin
@onready var _order_win: WidgetWindow = $OrderWin
@onready var _emotes_win: WidgetWindow = $EmotesWin
@onready var _letters_win: WidgetWindow = $LettersWin
@onready var _post_office_win: WidgetWindow = $PostOfficeWin
@onready var _bestia_storage_win: WidgetWindow = $BestiaStorageWin
@onready var _card_album_win: WidgetWindow = $CardAlbumWin
@onready var _deck_builder_win: WidgetWindow = $DeckBuilderWin
## Before the chat in the scene, so the chat draws over it and stays usable during a match.
@onready var _card_board: CardBoard = $CardBoard
@onready var _card_challenges: CardChallenges = $CardChallenges
@onready var _booster_opening: BoosterOpening = $BoosterOpening
@onready var _inn_win: WidgetWindow = $InnWin
@onready var _blackboard_win: WidgetWindow = $BlackboardWin
@onready var _quest_log_win: WidgetWindow = $QuestLogWin
@onready var _quest_tracker: QuestTracker = $QuestTracker
@onready var _quest_decide_dialog: QuestDecideDialog = $QuestDecideDialog
@onready var _breeding_farm_win: WidgetWindow = $BreedingFarmWin
@onready var _device_win: WidgetWindow = $DeviceWin
@onready var _mining_shaft_win: WidgetWindow = $MiningShaftWin
@onready var _bestia_orders_win: WidgetWindow = $BestiaOrdersWin
@onready var _auction_win: WidgetWindow = $AuctionWin
@onready var _survey_win: WidgetWindow = $SurveyWin
@onready var _stall_win: WidgetWindow = $StallWin
@onready var _city_sign_win: WidgetWindow = $CitySignWin
@onready var _town_works_win: WidgetWindow = $TownWorksWin
@onready var _stronghold_win: WidgetWindow = $StrongholdWin
@onready var _won_bought_win: WidgetWindow = $WonBoughtWin
@onready var _invitations: InvitationTray = $Invitations
@onready var _ground_drop_zone: GroundDropZone = $GroundDropZone
@onready var _master_profile: MasterProfile = $TopLeftColumn/MasterProfile
@onready var _bestia_party: BestiaParty = $TopLeftColumn/BestiaParty
@onready var _shortcuts: Shortcuts = $Shortcuts
@onready var _map_source: MapSource = $MapSource
@onready var _minimap: Minimap = $Minimap
@onready var _map_overlay: MapOverlay = $MapOverlay
@onready var _chat: Chat = $Chat
## Where the scene puts the chat, for a screen wide enough.
@onready var _chat_bottom := _chat.offset_bottom
@onready var _weather: Weather = $Weather
@onready var _map_marks: MapMarks = $MapMarks
@onready var _mark_name_popup: MarkNamePopup = $MarkNamePopup
@onready var _mark_delete_popup: MarkDeletePopup = $MarkDeletePopup
@onready var _obtained_items: ObtainedItems = $ObtainedItems
@onready var _item_info_popup: ItemInfoPopup = $ItemInfoPopup
@onready var _tutorial_coach: TutorialCoach = $TutorialCoach

## Item ids of the map charts, from items.yml. The minimap exists exactly while one of these is carried.
const _CHART_ENABLING_ITEM_IDS := [20]

const _LETTER_ICON := preload("res://Theme/Icons/mail.svg")
const _QUEST_ICON := preload("res://Theme/Icons/check.svg")
const _BESTIA_PROBLEM_ICON := preload("res://Theme/Icons/alert-triangle.svg")

## Said once when the map server stops accepting this session. Worded here rather than in [MapSource] for the
## reason the chat refusals are worded in [code]chat.gd[/code]: the code that detects a thing should not be
## the code that phrases it, or the phrasing cannot be translated.
const _MAP_UNAVAILABLE_TEXT := "MAP_UNAVAILABLE_SESSION"

## How far from the player a place or a mark still earns a bearing on the compass, in metres.
##
## About what the minimap spans at its own zoom, which is the point: the strip is a reading of the
## neighbourhood the player can already half-see, not an index of the world. Further out it would be
## answering a question the full map answers better.
const _COMPASS_RADIUS_METRES := 2000.0

## Most bearings one source may put on the strip at once. A player standing in a city is near dozens of
## named places, and a strip carrying all of them is a fence rather than a compass.
const _COMPASS_MAX_MARKS := 6

## How often the bearings are recomputed. The strip redraws itself every frame from what it holds; this is
## only how often *what it holds* is rebuilt, and a walking player does not change neighbourhood at 60 Hz.
const _COMPASS_REFRESH_SECONDS := 0.5

## Compass ink. Distinct from the wind's, and matching what the map draws each set in, so a bearing and the
## thing it points at are recognisably the same thing on both.
const _COMPASS_PLACE_COLOUR := Color(0.97, 0.93, 0.85)
const _COMPASS_MARK_COLOUR := Color(0.62, 0.85, 1.0)

## The charts the player was last seen holding, as a sorted signature. Compared rather than counted, so
## swapping one chart for another - which changes what is visible without changing how many are held -
## still drops the cache.
## Whether opening a storage brought the inventory up, so walking away from the storage puts it away again.
var _inventory_opened_by_storage := false
var _chart_signature: String = ""
var _holds_treasure_map := false
## `items.yml` id of an undug treasure map.
const _TREASURE_MAP_ITEM_ID := 22

var _compass_refresh_countdown: float = 0.0

## `card_album` in items.yml.
const _CARD_ALBUM_ITEM_ID := 952
## Whether each album, by player item id, held a card when the server last sent it. The client learns an album's
## cards only once it is opened, so an album missing here counts as holding some.
var _album_has_cards: Dictionary[int, bool] = {}

## What the master's sensing skills found, until it fades.
var _sensed := SensedMarks.new()

## How often the hidden map overlay's first screen is topped up in the background - see [method MapOverlay.warm].
const _MAP_WARM_SECONDS := 5.0
var _map_warm_countdown: float = 0.0

## The service picked on the map, or empty. Kept here rather than asked of the map each refresh because it is
## a waypoint: it stays on the compass however far the player walks from it, and while the map is closed.
var _selected_service: Dictionary = {}


## GroundDropZone and Shortcuts can't get their Inventory reference from an editor-wired
## NodePath: the Inventory node only comes into existence at runtime, when WidgetWindow
## instantiates its content in _ready(). So it's fetched here and assigned in code instead.
## The Inventory <-> Equipment pair is wired the same way and for the same reason: the inventory
## needs to know whether the character window is open (double-click then equips instead of uses)
## and which items are currently worn.
func _ready() -> void:
	var inventory := _inventory_win.get_content() as Inventory
	_ground_drop_zone.inventory = inventory
	_shortcuts.inventory = inventory
	_keep_chat_off_shortcuts()
	get_viewport().size_changed.connect(_keep_chat_off_shortcuts)
	_shortcuts.resized.connect(_keep_chat_off_shortcuts)
	(_emotes_win.get_content() as EmoteWindow).shortcuts = _shortcuts

	var equipment := (_character_win.get_content() as CharacterPanel).equipment
	inventory.equipment = equipment
	equipment.inventory = inventory
	inventory.equipment_window = _character_win
	equipment.equipment_updated.connect(inventory.refresh)
	equipment.gear_changed.connect(_on_gear_changed)

	# The crafting window has no toggle of its own: there is nothing to show until the server answers a
	# crafting-skill activation with what can be made, so the message is what opens it.
	var crafting := _crafting_win.get_content() as Crafting
	crafting.inventory = inventory
	crafting.recipes_offered.connect(_on_recipes_offered)

	# Same again for trading: two people agreeing to trade is what opens the window, and the exchange ending
	# is what closes it, so it has no toggle either. It needs the inventory to price a partial stack - the
	# server is asked for an amount the player is actually holding.
	var trade := _trade_win.get_content() as Trade
	trade.inventory = inventory
	trade.trade_opened.connect(_on_trade_opened)
	trade.trade_closed.connect(_on_trade_closed)

	# And the shop, for the same reason again: talking to a merchant at work is what opens it. Half of a
	# basket is filled from the inventory, which the shop prices while it is open.
	var shop := _shop_win.get_content() as Shop
	shop.inventory = inventory
	shop.connect_inventory()
	shop.shop_opened.connect(_on_shop_opened)
	shop.shop_closed.connect(_on_shop_closed)

	# Clicking an auction house is what opens it; selling there needs the inventory in view.
	var auction := _auction_win.get_content() as AuctionHousePanel
	auction.inventory = inventory
	auction.auction_opened.connect(_on_auction_opened)
	auction.auction_closed.connect(_on_auction_closed)
	auction.won_bought_requested.connect(_toggle_won_bought)

	# Won & Bought lists what waits at linked houses; it opens from the auction window and from the letters, and
	# hears Trade Agreement offers and notices whether open or not.
	var won_bought := _won_bought_win.get_content() as WonBoughtPanel
	won_bought.invitations = _invitations
	won_bought.notice.connect(_chat.system_line)

	# A Cartography cast at a theodolite opens the needle game.
	var survey := _survey_win.get_content() as SurveyGamePanel
	survey.survey_opened.connect(func() -> void: _survey_win.visible = true)
	survey.survey_closed.connect(func() -> void: _survey_win.visible = false)

	# A street stall opens when the server sends one; the seller lists from the bag, so it needs the inventory.
	var stall := _stall_win.get_content() as StallPanel
	stall.inventory = inventory
	stall.stall_opened.connect(_on_stall_opened)
	stall.stall_closed.connect(func() -> void: _stall_win.visible = false)
	# Clicking a standing city sign opens it; offers and notices about towns arrive whether it is open or not.
	var city_sign := _city_sign_win.get_content() as CitySignPanel
	city_sign.invitations = _invitations
	city_sign.notice.connect(_chat.system_line)
	city_sign.sign_opened.connect(func() -> void: _city_sign_win.visible = true)
	city_sign.sign_closed.connect(func() -> void: _city_sign_win.visible = false)

	# Donating needs the bag in view, as at the blackboard.
	var town_works := _town_works_win.get_content() as TownWorksPanel
	town_works.inventory = _inventory_win.get_content() as Inventory
	town_works.works_opened.connect(func() -> void:
		_town_works_win.visible = true
		_inventory_win.visible = true
	)
	town_works.works_closed.connect(func() -> void: _town_works_win.visible = false)
	# Clicking the guild's own Empyrite opens its Stronghold window, which shows each step invested there.
	var stronghold := _stronghold_win.get_content() as StrongholdPanel
	stronghold.stronghold_opened.connect(func() -> void: _stronghold_win.visible = true)
	stronghold.stronghold_closed.connect(func() -> void: _stronghold_win.visible = false)

	# The party and guild windows exist from the start, hidden: they listen for their rosters and invitations
	# whether open or not. Both speak through the chat, which is the client's one channel for notices.
	var party := _party_win.get_content() as PartyPanel
	party.invitations = _invitations
	party.notice.connect(_chat.system_line)

	var guild := _guild_win.get_content() as GuildPanel
	guild.invitations = _invitations
	guild.notice.connect(_chat.system_line)
	guild.refused.connect(_chat.error_line)
	guild.membership_changed.connect(_on_guild_membership_changed)

	var compendium := _compendium_win.get_content() as CompendiumPanel
	compendium.notice.connect(_chat.system_line)
	compendium.habitat_requested.connect(_on_habitat_requested)
	_map_source.habitat_species_changed.connect(compendium.show_habitat_species)

	(_letters_win.get_content() as LetterPanel).unread_changed.connect(_master_profile.show_unread_letters)
	(_letters_win.get_content() as LetterPanel).notice.connect(_chat.system_line)
	(_letters_win.get_content() as LetterPanel).won_bought_requested.connect(_toggle_won_bought)
	ConnectionManager.on(LetterArrivedSMSG).connect(_on_letter_arrived)

	# Talking to a postmaster at work is what opens it, as a merchant opens the shop.
	var post_office := _post_office_win.get_content() as PostOfficePanel
	post_office.notice.connect(_chat.system_line)
	post_office.post_office_opened.connect(_on_post_office_opened)
	post_office.post_office_closed.connect(func() -> void: _post_office_win.visible = false)

	# The ledger asks for the storage and a keeper sends it unasked; either way its arrival opens the window.
	var bestia_storage := _bestia_storage_win.get_content() as BestiaStoragePanel
	bestia_storage.storage_opened.connect(func() -> void: _bestia_storage_win.visible = true)

	# Double-clicking an album asks what it holds; the answer opens the window.
	var card_album := _card_album_win.get_content() as CardAlbumPanel
	card_album.album_opened.connect(func() -> void: _card_album_win.visible = true)
	card_album.inventory = inventory
	_wire_card_board()
	_wire_card_decks_button(inventory)

	# An innkeeper at work or a player-built inn sends its offer; that opens the window.
	(_inn_win.get_content() as InnPanel).inn_opened.connect(func() -> void: _inn_win.visible = true)
	_inn_win.visibility_changed.connect(func() -> void: inn_window_toggled.emit(_inn_win.visible))

	var blackboard := _blackboard_win.get_content() as BlackboardPanel
	blackboard.inventory = _inventory_win.get_content() as Inventory
	blackboard.blackboard_opened.connect(_on_blackboard_opened)
	blackboard.blackboard_closed.connect(func() -> void: _blackboard_win.visible = false)

	var quest_log := _quest_log_win.get_content() as QuestLogPanel
	quest_log.inventory = _inventory_win.get_content() as Inventory
	quest_log.notice.connect(_on_quest_notice)
	quest_log.decide_wanted.connect(_quest_decide_dialog.open)
	quest_log.quests_changed.connect(
		func() -> void: _quest_decide_dialog.close_unless_open(quest_log.quests_waiting_for_decision())
	)
	_quest_tracker.inventory = quest_log.inventory
	_quest_tracker.quest_log = quest_log
	ConnectionManager.on(ParcelArrivedSMSG).connect(_on_parcel_arrived)
	ConnectionManager.on(BestiaNewsSMSG).connect(_on_bestia_news)
	ConnectionManager.on(SenseMarksSMSG).connect(_on_sense_marks)
	ConnectionManager.on(GmManaLayerSMSG).connect(_minimap.set_gm_mana_layer)
	ConnectionManager.on(GmManaLayerSMSG).connect(_map_overlay.set_gm_mana_layer)
	ConnectionManager.on(MapMarkersChangedSMSG).connect(func(message: MapMarkersChangedSMSG) -> void:
		_map_source.set_marker_revision(message.Revision)
	)
	ConnectionManager.on(FactionStandingSMSG).connect(_on_faction_standing)

	# Clicking an own Breeding Farm is what opens it. An Incubator opens the shared device window below.
	(_breeding_farm_win.get_content() as BreedingFarmPanel).farm_opened.connect(
		func() -> void: _breeding_farm_win.visible = true
	)
	# Every device loaded now and emptied later shares one window, titled for the device that opened it.
	var device := _device_win.get_content() as DevicePanel
	device.inventory = inventory
	device.device_opened.connect(
		func(title: String) -> void:
			_device_win.window_title = title
			_device_win.visible = true
	)
	# Clicking an own mining shaft shows the ore left in its reach.
	(_mining_shaft_win.get_content() as MiningShaftPanel).shaft_opened.connect(
		func() -> void:
			_mining_shaft_win.window_title = tr("MINING_SHAFT_TITLE")
			_mining_shaft_win.visible = true
	)
	ConnectionManager.on(OperationSuccess).connect(_on_breeding_success)

	# Gold is coins in the bag, so the inventory is what knows how much the profile should show.
	inventory.gold_changed.connect(_master_profile.show_gold)
	# Swapping goods with an own bestia from the world's right-click menu needs the bags in view.
	inventory.exchange_opened.connect(_on_exchange_opened)
	inventory.storage_left.connect(_on_storage_left)
	_inventory_win.visibility_changed.connect(func() -> void:
		if not _inventory_win.visible:
			_inventory_opened_by_storage = false
	)
	# And from the party panel, whose rows offer it for whoever stands close enough - which the inventory works out.
	inventory.partners_in_reach_changed.connect(_bestia_party.show_exchange_partners)
	_bestia_party.exchange_requested.connect(inventory.open_exchange_with)
	var orders := _bestia_orders_win.get_content() as BestiaOrdersPanel
	orders.title_changed.connect(func(title: String) -> void: _bestia_orders_win.window_title = title)
	_bestia_party.orders_requested.connect(func(bestia: BestiaInfo) -> void:
		orders.open_for(bestia)
		_bestia_orders_win.visible = true
	)
	_master_profile.show_gold(inventory.gold())

	# The map lives beside the game rather than inside it: both views draw from one MapSource, so panning
	# the overlay warms the minimap. EntityManager is a sibling of this node under Game and is what the
	# views ask for the player's position.
	var entities := EntityManager.get_instance()
	if entities == null:
		# Said out loud because it used to be silent. Both views keep whatever they are handed for the
		# life of the scene, so a null here is not a map that recovers on the next frame - it is a map
		# stuck on the world origin, showing fog and no player marker, for the whole session.
		push_error("No EntityManager for the map views; the map cannot follow the player.")

	_minimap.setup(_map_source, entities)
	_map_overlay.setup(_map_source, entities)

	# The map draws no text of its own, so a map that has stopped working reports itself where the other
	# window-less refusals do. Connected before the first request, so a refusal of it is not missed.
	_map_source.map_unavailable.connect(_on_map_unavailable)

	_map_marks.marks_changed.connect(_on_marks_changed)
	_minimap.set_marks(_map_marks)
	_map_overlay.set_marks(_map_marks)
	_map_overlay.mark_requested.connect(_on_mark_requested)
	_map_overlay.mark_delete_requested.connect(_on_mark_clicked)
	_map_overlay.mark_rename_requested.connect(_on_mark_rename_requested)
	_minimap.pointed.connect(func(at: Vector2) -> void: _map_overlay.open_at(at))
	var scry := ScryView.get_instance()
	if scry != null:
		scry.map_requested.connect(_map_overlay.open)
	_map_overlay.place_selected.connect(_on_place_selected)
	_map_overlay.service_selected.connect(_on_service_selected)

	# The legend and the grid are the master's, kept in their notebook beside their marks: the overlay reports a
	# change, the notebook keeps it, and whatever it holds - set here or in the web client - is what is drawn.
	_map_overlay.hidden_services_changed.connect(_map_marks.set_hidden_services)
	_map_marks.hidden_services_changed.connect(_on_hidden_services_changed)
	_map_overlay.grid_overlay_changed.connect(_map_marks.set_grid_overlay)
	_map_marks.grid_overlay_changed.connect(_map_overlay.set_grid_overlay)

	_map_source.fetch_meta()
	_map_marks.watch()

	# The one thing the client needs to know about its own fog is which charts it holds, and that arrives
	# with the inventory it was already being sent. No map channel message, no coverage-changed push.
	inventory.inventory_updated.connect(_on_inventory_updated.bind(inventory))
	_on_inventory_updated(inventory)

	inventory.items_gained.connect(_on_items_gained)
	_booster_opening.closed.connect(_log_gains)

	# The chat reports a hover and does not word or place anything itself, the same split the map popups use.
	_chat.item_hovered.connect(_item_info_popup.show_for)
	_chat.item_hover_ended.connect(_item_info_popup.hide)

	_register_tutorial_targets()


func _register_tutorial_targets() -> void:
	var targets := _master_profile.tutorial_targets()
	var equipment := (_character_win.get_content() as CharacterPanel).equipment
	targets.merge(equipment.tutorial_targets())
	targets[&"inventory"] = _inventory_win.get_content()
	targets[&"inventory_window"] = _inventory_win
	targets[&"equipment"] = equipment
	targets.merge(_shortcuts.tutorial_targets())
	targets[&"buff_list"] = $BuffList
	targets[&"chat_input"] = _chat.chat_input
	targets[&"minimap"] = _minimap
	targets[&"map_overlay"] = _map_overlay
	targets[&"weather"] = _weather
	targets[&"respawn"] = $Death/Panel/CenterContainer/PanelContainer/VBoxContainer/RespawnButton
	targets[&"crafting_window"] = _crafting_win
	targets[&"crafting_discover"] = _crafting_win.get_content().get_node("Margin/Body/MakePage/RecipeColumn/DiscoverButton")
	targets[&"shop"] = _shop_win.get_content()
	targets[&"auction"] = _auction_win.get_content()
	targets[&"quest_tracker"] = _quest_tracker
	targets[&"compendium_window"] = _compendium_win
	targets[&"letters_window"] = _letters_win
	targets[&"invitations"] = _invitations
	targets[&"bestia_party"] = _bestia_party
	targets[&"orders_window"] = _bestia_orders_win
	targets[&"deck_builder_window"] = _deck_builder_win
	for target_id in targets:
		_tutorial_coach.register_target(target_id, targets[target_id])


func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("toggle_map"):
		_map_overlay.toggle()
		get_viewport().set_input_as_handled()


func _process(delta: float) -> void:
	_map_warm_countdown -= delta
	if _map_warm_countdown <= 0.0:
		_map_warm_countdown = _MAP_WARM_SECONDS
		# Cheap when nothing moved: the source skips every tile it already holds. Asking again is what picks
		# up ground the player has walked towards, and the first ask after a chart change.
		_map_overlay.warm()

	_compass_refresh_countdown -= delta
	if _compass_refresh_countdown <= 0.0:
		_compass_refresh_countdown = _COMPASS_REFRESH_SECONDS
		_update_compass_marks()


## Puts the nearby world places and the player's own marks on the compass strip.
##
## Two sources rather than one merged list, because [method CompassStrip.set_marks] is keyed by source and
## they change on different schedules - the marks when the player edits one, the places when a tile arrives -
## so merging them would mean rebuilding both to change either.
func _update_compass_marks() -> void:
	var compass := _weather.compass()
	if compass == null:
		return

	var at: Variant = _minimap.player_metres()
	if at == null:
		compass.clear_marks(&"places")
		compass.clear_marks(&"marks")
		compass.clear_marks(&"service")
		compass.clear_marks(&"sensed")
		return

	var here: Vector2 = at

	var place_marks: Array = []
	for place in _map_source.places_near(here, _COMPASS_RADIUS_METRES, _COMPASS_MAX_MARKS):
		var label := _map_overlay.label_of(place)
		if label.is_empty():
			continue
		place_marks.append(_bearing_mark(here, place, label, _COMPASS_PLACE_COLOUR))

	var own_marks: Array = []
	for mark in _map_marks.all():
		var to := Vector2(float(mark["x"]), float(mark["y"]))
		if here.distance_to(to) > _COMPASS_RADIUS_METRES:
			continue
		own_marks.append(_bearing_mark(here, mark, str(mark["name"]), _COMPASS_MARK_COLOUR))
		if own_marks.size() >= _COMPASS_MAX_MARKS:
			break

	# The selected service is a waypoint rather than a reading of the neighbourhood, so neither the radius nor
	# the cap applies to it.
	var service_marks: Array = []
	if not _selected_service.is_empty():
		service_marks.append(_bearing_mark(
			here,
			_selected_service,
			_map_overlay.service_label(_selected_service),
			MapView.service_colour(str(_selected_service.get("kind", "")))
		))

	compass.set_marks(&"places", place_marks)
	compass.set_marks(&"marks", own_marks)
	compass.set_marks(&"service", service_marks)
	compass.set_marks(&"sensed", _sensed.compass_marks(here))


func _on_sense_marks(message: SenseMarksSMSG) -> void:
	_sensed.add(message)
	var at: Variant = _minimap.player_metres()
	if at != null:
		_chat.system_line(SensedMarks.summary(message, at))
	_compass_refresh_countdown = 0.0


## One strip entry for something at a map position.
##
## The map's frame is x-east, y-north; [method CompassStrip.bearing_between] takes a [Vector3] in the game's
## frame, where north is +z. So the y of a map position becomes the z of the vector, which is the same swap
## [method MapView.player_metres] performs in the other direction and for the same reason.
func _bearing_mark(here: Vector2, at: Dictionary, label: String, colour: Color) -> Dictionary:
	var to := Vector2(float(at.get("x", 0.0)), float(at.get("y", 0.0)))

	return {
		"bearing": CompassStrip.bearing_between(
			Vector3(here.x, 0.0, here.y), Vector3(to.x, 0.0, to.y)
		),
		"colour": colour,
		"label": label,
	}


func _on_marks_changed() -> void:
	_minimap.redraw()
	_map_overlay.redraw()
	_update_compass_marks()


## Asked from the map's card: what it should be called now.
func _on_mark_rename_requested(index: int) -> void:
	var existing: Array[Dictionary] = _map_marks.all()
	if index < 0 or index >= existing.size():
		return

	_listen_once(_mark_name_popup.submitted, func(entered: String) -> void: _map_marks.rename(index, entered))
	_mark_name_popup.ask(_popup_spot(_mark_position(existing[index])), str(existing[index]["name"]))


## Asked for from the map: ask what to call it, and store it if the player says.
func _on_mark_requested(at: Vector2) -> void:
	if _map_marks.count() >= MapMarks.MAX_MARKS:
		# Said where the other window-less refusals are said, rather than opening the popup and rejecting
		# the answer - the player has not done anything wrong yet, and being asked for a name that cannot
		# be kept is the worse version of this.
		_chat.error_line(tr("MARKS_FULL"))
		return

	_ask_for_name(at, func(entered: String) -> void: _map_marks.add(entered, at))


## Asked from the map's card: confirm before taking it away, since there is no undo for a note the player wrote.
func _on_mark_clicked(index: int) -> void:
	var existing: Array[Dictionary] = _map_marks.all()
	if index < 0 or index >= existing.size():
		return

	_listen_once(
		_mark_delete_popup.confirmed,
		func() -> void: _map_marks.remove(index)
	)
	_mark_delete_popup.ask(_popup_spot(_mark_position(existing[index])), str(existing[index]["name"]))


## Opens the name popup beside [param world], with exactly one listener on the answer.
func _ask_for_name(world: Vector2, on_submitted: Callable) -> void:
	_listen_once(_mark_name_popup.submitted, on_submitted)
	_mark_name_popup.ask(_popup_spot(world))


## Where a popup about [param world] opens: beside that point on the open map, else beside the pointer. In the
## viewport's coordinates, which is what an embedded popup is placed in - not the screen's.
func _popup_spot(world: Vector2) -> Vector2i:
	if _map_overlay.visible:
		return Vector2i(_map_overlay.viewport_position_of(world))
	return Vector2i(get_viewport().get_mouse_position())


static func _mark_position(mark: Dictionary) -> Vector2:
	return Vector2(float(mark["x"]), float(mark["y"]))


## Wires [param handler] to [param subject] as the only listener, for one firing.
##
## Both popups are asked the same question repeatedly about different marks, and each answer means whatever
## the question that opened it meant - so a listener left connected from last time would delete the mark
## before the one the player is looking at now. Cleared and reconnected per question rather than bound once.
func _listen_once(subject: Signal, handler: Callable) -> void:
	for connection in subject.get_connections():
		subject.disconnect(connection["callable"])

	subject.connect(handler, CONNECT_ONE_SHOT)


## A place picked on the map is highlighted there and refreshed onto the compass immediately, rather than
## waiting out the refresh interval - a click is the one moment the player is looking for the answer.
func _on_place_selected(_place: Dictionary) -> void:
	_update_compass_marks()


## A service picked on the map goes on the compass, or comes off it - an empty [param service] is the map
## saying the selection went away: the player picked something else or hid its kind, or its building is gone.
func _on_service_selected(service: Dictionary) -> void:
	_selected_service = service
	_update_compass_marks()


func _on_hidden_services_changed(kinds: Array[String]) -> void:
	_map_overlay.set_hidden_services(kinds)
	_minimap.set_hidden_services(kinds)


## Shows or hides both map views, and drops the tiles that depended on the old charts.
##
## Charts are the only source of map knowledge, so a player holding none would have a minimap of solid fog -
## which reads as a broken widget rather than as something to go and earn. The overlay is gated on the same
## thing for the same reason, and because an ungated one goes on asking the server for tiles of ground the
## player has no way to see.
##
## Only the personal tiles go. A fully charted tile is the same picture for everybody and does not become a
## different one when its owner charts more land, so charting does not throw away the part of the map that
## was already complete.
func _on_inventory_updated(inventory: Inventory) -> void:
	# The master's bag whoever is driven: the server reads charts off the master's container.
	var entities := EntityManager.get_instance()
	var master_entity_id := entities.get_owned_master_entity_id() if entities != null else 0

	_note_treasure_maps(inventory.held_instances(master_entity_id))

	var held: Array[String] = []
	for item in inventory.held_instances(master_entity_id):
		if item.item.item_id in _CHART_ENABLING_ITEM_IDS:
			held.append("%d:%d" % [item.item.item_id, item.player_item_id])

	held.sort()
	var signature := ",".join(held)
	if signature == _chart_signature:
		return

	_chart_signature = signature
	_map_warm_countdown = 0.0
	_minimap.set_has_chart(not held.is_empty() or _holds_treasure_map)
	_map_overlay.set_has_chart(not held.is_empty() or _holds_treasure_map)
	(_compendium_win.get_content() as CompendiumPanel).set_has_chart(not held.is_empty())
	_map_source.set_chart_signature(signature)


## A treasure map in the bag opens both maps even without a chart; its circle comes as a map marker.
func _note_treasure_maps(items: Array) -> void:
	var holds := items.any(func(item: InventoryItemResource) -> bool: return item.item.item_id == _TREASURE_MAP_ITEM_ID)
	if _holds_treasure_map == holds:
		return
	_holds_treasure_map = holds
	_minimap.set_has_chart(not _chart_signature.is_empty() or _holds_treasure_map)
	_map_overlay.set_has_chart(not _chart_signature.is_empty() or _holds_treasure_map)


func _on_map_unavailable() -> void:
	_chat.system_line(tr(_MAP_UNAVAILABLE_TEXT))


## Said twice on purpose: the banner is for the player who is looking at the world and will not read the
## chat, the chat line is the record they can scroll back to and ask what the thing actually was.
##
## The cards of a booster are held back until its show is over, and then only go to the chat: the player has just
## seen every one of them.
func _on_items_gained(gains: Array) -> void:
	var told := _booster_opening.claim(gains)
	_obtained_items.show_gains(told)
	_log_gains(told)


func _log_gains(gains: Array) -> void:
	for gain in gains:
		_chat.obtained_line(gain["item"], gain["amount"])


## Taken off before put on, so a swap reads in the order it happened.
func _on_gear_changed(taken_off: Array[EquippedItem], put_on: Array[EquippedItem]) -> void:
	var item_db := ItemDB.get_instance()
	for piece in taken_off:
		var item := item_db.get_item(piece.ItemId)
		if item != null:
			_chat.unequipped_line(item, piece.UpgradeLevel)

	for piece in put_on:
		var item := item_db.get_item(piece.ItemId)
		if item != null:
			_chat.equipped_line(item, piece.UpgradeLevel)


func _on_master_profile_inventory_win_toggled() -> void:
	_inventory_win.visible = !_inventory_win.visible
	_skills.visible = false


func _on_exchange_opened() -> void:
	if not _inventory_win.visible:
		_inventory_win.visible = true
		_inventory_opened_by_storage = true
	_skills.visible = false


func _on_storage_left() -> void:
	if _inventory_opened_by_storage:
		_inventory_win.visible = false


func _on_shortcuts_skills_win_toggled() -> void:
	_skills.visible = !_skills.visible
	_inventory_win.visible = false
	if _skills.visible:
		var skills_content := _skills.get_content() as Skills
		if skills_content:
			skills_content.request_refresh()


## Unlike Skills, the character window deliberately does not close the inventory: equipping works by dragging from
## one into the other, so both have to be visible at the same time.
func _on_master_profile_character_win_toggled() -> void:
	_character_win.visible = !_character_win.visible
	_skills.visible = false
	if _character_win.visible:
		(_character_win.get_content() as CharacterPanel).status_points.request_refresh()


## Brought forward by the server rather than by the player, so activating Carpentry at a workbench opens the
## window whether or not it was already up. The skills window closes because the player almost certainly
## activated the skill from it and would otherwise be reading two lists at once.
func _on_recipes_offered() -> void:
	_crafting_win.visible = true
	_skills.visible = false


## Opened by the server, like the crafting window. The inventory comes up with it because a trade is made of
## dragging out of it, and closing it would leave the player nothing to offer.
func _on_trade_opened() -> void:
	_trade_win.visible = true
	_inventory_win.visible = true
	_skills.visible = false


func _on_trade_closed() -> void:
	_trade_win.visible = false


## Opened by the server like the trade window, and the inventory comes up with it for the same reason: half
## of a shop is selling, and a player who cannot see what they are carrying can only buy.
func _on_shop_opened() -> void:
	_shop_win.visible = true
	_inventory_win.visible = true
	_skills.visible = false
	# Sizes settle one frame after the windows show.
	await get_tree().process_frame
	_dock_side_by_side(_shop_win, _inventory_win)


## On a narrow screen the chat reaches the shortcut bar, which it would draw over. It then sits above the bar.
func _keep_chat_off_shortcuts() -> void:
	const GAP := 8.0
	var bar := _shortcuts.get_rect()
	var bottom := _chat_bottom
	if _chat.get_rect().end.x + GAP > bar.position.x:
		bottom = bar.position.y - GAP - size.y
	var moved := bottom - _chat.offset_bottom
	_chat.offset_top += moved
	_chat.offset_bottom += moved


## Puts [param left] and [param right] next to each other, the pair centred in the viewport.
func _dock_side_by_side(left: Control, right: Control) -> void:
	const GAP := 8.0
	var bounds := get_viewport().get_visible_rect().size
	var left_size := left.size * left.scale
	var right_size := right.size * right.scale
	var width := left_size.x + GAP + right_size.x
	var top := maxf(0.0, (bounds.y - maxf(left_size.y, right_size.y)) / 2.0)
	var start := maxf(0.0, (bounds.x - width) / 2.0)

	left.position = Vector2(start, top).round()
	right.position = Vector2(start + left_size.x + GAP, top).round()


func _on_shop_closed() -> void:
	_shop_win.visible = false


func _on_auction_opened() -> void:
	_auction_win.visible = true
	_inventory_win.visible = true


func _on_auction_closed() -> void:
	_auction_win.visible = false


func _on_stall_opened(mine: bool) -> void:
	_stall_win.visible = true
	if mine:
		_inventory_win.visible = true


func _toggle_won_bought() -> void:
	_won_bought_win.visible = !_won_bought_win.visible


## Neither closes another window: the party and guild windows are looked at beside whatever else is open.
func _on_master_profile_party_win_toggled() -> void:
	_party_win.visible = !_party_win.visible


func _on_master_profile_guild_win_toggled() -> void:
	var guild := _guild_win.get_content() as GuildPanel
	if guild == null or not guild.is_in_guild():
		return
	_guild_win.visible = !_guild_win.visible


func _on_shortcuts_emotes_win_toggled() -> void:
	_emotes_win.visible = !_emotes_win.visible


func _on_master_profile_quest_log_win_toggled() -> void:
	_quest_log_win.visible = !_quest_log_win.visible


## A quest ended or started closing: told in the chat and as a toast, as a letter is.
func _on_quest_notice(text: String) -> void:
	_chat.system_line(text)
	_obtained_items.show_notice(_QUEST_ICON, text)


func _on_master_profile_compendium_win_toggled() -> void:
	_compendium_win.visible = !_compendium_win.visible


func _on_master_profile_order_win_toggled() -> void:
	_order_win.visible = !_order_win.visible


## The World Gauge answers with the Order window's own message, so reading it opens the window.
func _on_faction_standing(message: FactionStandingSMSG) -> void:
	if message.TPercent > 0:
		_order_win.visible = true


func _on_master_profile_letters_win_toggled() -> void:
	_letters_win.visible = !_letters_win.visible


func _on_master_profile_deck_builder_win_toggled() -> void:
	_deck_builder_win.visible = !_deck_builder_win.visible


## Opening asks the server what can be made here; the window comes up when the answer does.
func _on_master_profile_crafting_win_toggled() -> void:
	if _crafting_win.visible:
		_crafting_win.visible = false
	elif ConnectionManager.is_ready_to_send():
		CraftingRequests.open_crafting()


## An egg laid or hatched happens while the owner may be anywhere, so the chat says it.
func _on_breeding_success(message: OperationSuccess) -> void:
	if message.CodeName in ["breeding_egg_laid", "bestia_hatched"]:
		_chat.system_line(tr("SUCCESS_%s" % message.CodeName.to_upper()))


## Packing a parcel needs the bag in view, as selling at the auction house does.
func _on_post_office_opened() -> void:
	_post_office_win.visible = true
	_inventory_win.visible = true


## Handing in or posting a quest needs the bag in view, as at the post office.
func _on_blackboard_opened() -> void:
	_blackboard_win.visible = true
	_inventory_win.visible = true


func _on_parcel_arrived(msg: ParcelArrivedSMSG) -> void:
	var text := tr("PARCEL_ARRIVED") % [msg.SenderName, msg.OfficeName]
	_chat.system_line(text)
	_obtained_items.show_notice(_LETTER_ICON, text)


## Said over the world as well as in chat: a letter is easy to miss in a busy chat log.
func _on_letter_arrived(msg: LetterArrivedSMSG) -> void:
	var text := tr("LETTERS_ARRIVED") % msg.Letter.SenderName
	_chat.system_line(text)
	_obtained_items.show_notice(_LETTER_ICON, text)


## Opens the map on the species, which is what the player asked to see.
func _on_habitat_requested(species_id: int) -> void:
	_map_source.set_habitat_species(species_id)
	if species_id != 0:
		_map_overlay.open()


## A guild window open on a guild the player has just left would show a guild that no longer has them.
func _on_guild_membership_changed(in_guild: bool) -> void:
	_master_profile.set_guild_available(in_guild)
	if not in_guild:
		_guild_win.visible = false


## Only news that asks the master to act shows on screen; the rest waits in the chat's Bestias tab.
func _on_bestia_news(message: BestiaNewsSMSG) -> void:
	if not BestiaWords.is_problem(message.Kind):
		return
	var bestia := EntityManager.get_instance().get_owned_bestias().filter(
		func(owned: BestiaInfo) -> bool: return owned.PlayerBestiaId == message.PlayerBestiaId
	)
	var who: String = OwnedSlots.name_of(bestia[0]) if not bestia.is_empty() else ""
	_obtained_items.show_notice(_BESTIA_PROBLEM_ICON, "%s: %s" % [who, BestiaWords.news_line(message)])


## A view of a running match opens the board; the master closes it from the result screen.
## Decks are built from the cards in the master's bag and in its albums: the server's CardDecks.ownedCopies.
func _wire_card_decks_button(inventory: Inventory) -> void:
	var refresh := func() -> void:
		var entities := EntityManager.get_instance()
		var master_entity_id := entities.get_owned_master_entity_id() if entities != null else 0
		var available := not inventory.cards_held(master_entity_id).is_empty()
		for album in inventory.held_of(master_entity_id, [_CARD_ALBUM_ITEM_ID]):
			available = available or _album_has_cards.get(album.player_item_id, true)
		_master_profile.set_decks_available(available)

	inventory.inventory_updated.connect(refresh)
	ConnectionManager.on(CardAlbumSMSG).connect(func(album: CardAlbumSMSG) -> void:
		_album_has_cards[album.AlbumPlayerItemId] = not album.Cards.is_empty()
		refresh.call()
	)
	refresh.call()


## Both stand next to each other when the match starts, and may walk apart later.
func _seat_card_masters(view: CardMatchViewSMSG) -> void:
	var entities := EntityManager.get_instance()
	_card_board.seat_masters(entities.find_master(view.Masters[view.Seat].Name), entities.find_master(view.Masters[1 - view.Seat].Name))


func _wire_card_board() -> void:
	_card_challenges.invitations = _invitations
	_card_challenges.deck_builder_requested.connect(func() -> void: _deck_builder_win.visible = true)
	ConnectionManager.on(CardMatchViewSMSG).connect(func(view: CardMatchViewSMSG) -> void:
		_card_board.visible = true
		if _card_board.match_id() != view.MatchId:
			_seat_card_masters(view)
		_card_board.show_view(view))
	ConnectionManager.on(CardMatchEndSMSG).connect(func(end: CardMatchEndSMSG) -> void:
		_card_board.visible = true
		_card_board.show_end(end))
	_card_board.closed.connect(func() -> void: _card_board.visible = false)
	_card_board.move_chosen.connect(func(kind: String, fields: Dictionary) -> void:
		var action = CardRequests.card_action(_card_board.match_id(), kind)
		for field in fields:
			action.set(field, fields[field])
		CardRequests.send_card_action(action))
