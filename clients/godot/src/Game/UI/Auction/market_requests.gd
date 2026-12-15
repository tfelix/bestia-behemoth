class_name MarketRequests

## Buying and selling: merchants' counters, auction houses, street stalls and what waits to be picked up.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Trades a whole basket of ShopLines as one. Nothing is applied locally - the answering ShopOfferSMSG
## redraws the counter, which is also how a refusal corrects itself.
##
## [param expected_balance] is the balance of the last ShopQuoteSMSG: positive when the town pays us. The
## server refuses a trade that would come out worse, so we never pay more than we were shown.
static func shop_trade(merchant_entity_id: int, lines: Array[ShopLine], expected_balance: int) -> void:
	var msg = ShopTradeCMSG.new()
	msg.MerchantEntityId = merchant_entity_id
	msg.Lines.assign(lines)
	msg.ExpectedBalance = expected_balance
	ConnectionManager.send(msg)


## Asks what a basket of ShopLines would come to. Answered by a ShopQuoteSMSG.
static func shop_quote(merchant_entity_id: int, lines: Array[ShopLine]) -> void:
	var msg = ShopQuoteCMSG.new()
	msg.MerchantEntityId = merchant_entity_id
	msg.Lines.assign(lines)
	ConnectionManager.send(msg)


## Asks one page of the market at [param house_entity_id]. Answered by an AuctionListingsSMSG. With
## [param with_essence], only goods holding an essence of [param essence_bestia_ids] (empty: any species) in
## [param essence_tier] (empty: any gem).
static func search_auctions(
	house_entity_id: int, category: int, min_level: int, max_level: int, item_ids: Array[int], mine: bool, page: int,
	with_essence := false, essence_bestia_ids: Array[int] = [], essence_tier := ""
) -> void:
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
	ConnectionManager.send(msg)


## Buys a whole listing. Answered by an AuctionPurchasedSMSG, or an OperationError when somebody was faster.
static func buy_auction_listing(house_entity_id: int, listing_id: int) -> void:
	var msg = BuyAuctionListingCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	ConnectionManager.send(msg)


## Puts [param amount] of a held pile on the seller's own stall for [param price] coins the lot. Answered by a
## StreetStallSMSG, or an OperationError when the stall is full.
static func list_on_stall(stall_entity_id: int, player_item_id: int, amount: int, price: int) -> void:
	var msg = StallListCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	msg.Price = price
	ConnectionManager.send(msg)


static func unlist_from_stall(stall_entity_id: int, listing_id: int) -> void:
	var msg = StallUnlistCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.ListingId = listing_id
	ConnectionManager.send(msg)


## Buys a whole offer. Answered by a StreetStallSMSG, or an OperationError when somebody was faster.
static func buy_from_stall(stall_entity_id: int, listing_id: int) -> void:
	var msg = StallBuyCMSG.new()
	msg.StallEntityId = stall_entity_id
	msg.ListingId = listing_id
	ConnectionManager.send(msg)


## Puts [param amount] of a held pile up for the whole lot: at a fixed [param price] when [param days] is 0, else as
## an auction of that many days starting at [param price]. Answered by the seller's listings.
static func list_auction_item(
	house_entity_id: int, player_item_id: int, amount: int, price: int, days: int = 0, buyout: int = 0
) -> void:
	var msg = ListAuctionItemCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	msg.Price = price
	msg.DurationDays = days
	msg.Buyout = buyout
	ConnectionManager.send(msg)


## Bids [param amount] on an auction. Answered by the refreshed board, or an OperationError.
static func bid_auction(house_entity_id: int, listing_id: int, amount: int) -> void:
	var msg = BidAuctionCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	msg.Amount = amount
	ConnectionManager.send(msg)


static func cancel_auction_listing(house_entity_id: int, listing_id: int) -> void:
	var msg = CancelAuctionListingCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.ListingId = listing_id
	ConnectionManager.send(msg)


## The owner's requests at their own house. Each is answered by the house window again.
static func set_auction_fee(house_entity_id: int, percent: int) -> void:
	var msg = SetAuctionFeeCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.Percent = percent
	ConnectionManager.send(msg)


static func collect_auction_till(house_entity_id: int) -> void:
	var msg = CollectAuctionTillCMSG.new()
	msg.HouseEntityId = house_entity_id
	ConnectionManager.send(msg)


static func tear_down_auction_house(house_entity_id: int) -> void:
	var msg = TearDownAuctionHouseCMSG.new()
	msg.HouseEntityId = house_entity_id
	ConnectionManager.send(msg)


static func answer_trade_agreement(offer_id: int, accept: bool) -> void:
	var msg = AnswerTradeAgreementCMSG.new()
	msg.OfferId = offer_id
	msg.Accept = accept
	ConnectionManager.send(msg)


static func cut_trade_link(house_entity_id: int, partner_master_id: int) -> void:
	var msg = CutTradeLinkCMSG.new()
	msg.HouseEntityId = house_entity_id
	msg.PartnerMasterId = partner_master_id
	ConnectionManager.send(msg)


## Asks for everything bought or won that waits at a linked house. Answered by a PickupsSMSG.
static func request_pickups() -> void:
	ConnectionManager.send(RequestPickupsCMSG.new())


static func collect_pickup(pickup_id: int) -> void:
	var msg = CollectPickupCMSG.new()
	msg.PickupId = pickup_id
	ConnectionManager.send(msg)


static func post_pickup(pickup_id: int) -> void:
	var msg = PostPickupCMSG.new()
	msg.PickupId = pickup_id
	ConnectionManager.send(msg)
