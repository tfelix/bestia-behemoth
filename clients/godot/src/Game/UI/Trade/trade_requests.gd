class_name TradeRequests

## A trade between two players.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Asks the player behind [param target_entity_id] to trade. Refused with an OperationError when they are
## out of reach, already trading, or not somebody who can trade yet.
static func request_trade(target_entity_id: int) -> void:
	var msg = RequestTradeCMSG.new()
	msg.TargetEntityId = target_entity_id
	ConnectionManager.send(msg)


## Answers the prompt a TradeRequestSMSG raised.
static func answer_trade_request(trade_id: int, accept: bool) -> void:
	var msg = AnswerTradeRequestCMSG.new()
	msg.TradeId = trade_id
	msg.Accept = accept
	ConnectionManager.send(msg)


## Puts an item into our side of the trade. Nothing is applied locally: the answering TradeStateSMSG is what
## draws it, which is also how a refusal corrects itself.
## [param player_item_id] names the held pile or copy, as InventoryItem.player_item_id does.
static func offer_trade_item(trade_id: int, player_item_id: int, amount: int) -> void:
	var msg = OfferTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.PlayerItemId = player_item_id
	msg.Amount = amount
	ConnectionManager.send(msg)


## Puts one of our party bestias into our side of the trade, through the same message as an item. Without
## [param accept_carried_items] a bestia that carries or wears items is refused with
## TRADE_BESTIA_CARRIES_ITEMS, so the player can be asked first.
static func offer_trade_bestia(trade_id: int, entity_id: int, accept_carried_items: bool) -> void:
	var msg = OfferTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.BestiaEntityId = entity_id
	msg.AcceptCarriedItems = accept_carried_items
	ConnectionManager.send(msg)


## Takes one of our bestias back out of our offer.
static func retract_trade_bestia(trade_id: int, player_bestia_id: int) -> void:
	var msg = RetractTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.PlayerBestiaId = player_bestia_id
	ConnectionManager.send(msg)


## Takes one line back out of our own offer. [param offer_slot_id] is the id the server gave that line, not
## an item id - two lines of the same item are separate offers.
static func retract_trade_item(trade_id: int, offer_slot_id: int) -> void:
	var msg = RetractTradeItemCMSG.new()
	msg.TradeId = trade_id
	msg.OfferSlotId = offer_slot_id
	ConnectionManager.send(msg)


## Locks or unlocks our side. Any change to either offer clears both locks again.
static func set_trade_lock(trade_id: int, locked: bool) -> void:
	var msg = SetTradeLockCMSG.new()
	msg.TradeId = trade_id
	msg.Locked = locked
	ConnectionManager.send(msg)


## The final commitment. Accepted only once both sides are locked; the exchange runs on the second one.
static func confirm_trade(trade_id: int) -> void:
	var msg = ConfirmTradeCMSG.new()
	msg.TradeId = trade_id
	ConnectionManager.send(msg)


## Calls the trade off. Allowed from either side up until the second confirmation.
static func cancel_trade(trade_id: int) -> void:
	var msg = CancelTradeCMSG.new()
	msg.TradeId = trade_id
	ConnectionManager.send(msg)
