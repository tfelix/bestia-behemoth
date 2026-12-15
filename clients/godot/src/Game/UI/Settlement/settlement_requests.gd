class_name SettlementRequests

## Founding and keeping towns, and the inn a town offers.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Names the town the next Founder cast plants. Answered by a SettlementPlannedSMSG or an OperationError.
static func plan_settlement(town_name: String) -> void:
	var msg = PlanSettlementCMSG.new()
	msg.Name = town_name
	ConnectionManager.send(msg)


static func tear_down_settlement(sign_entity_id: int) -> void:
	var msg = TearDownSettlementCMSG.new()
	msg.SignEntityId = sign_entity_id
	ConnectionManager.send(msg)


## Offers the town of the sign to a master standing nearby.
static func offer_settlement(sign_entity_id: int, master_name: String) -> void:
	var msg = OfferSettlementCMSG.new()
	msg.SignEntityId = sign_entity_id
	msg.MasterName = master_name
	ConnectionManager.send(msg)


static func answer_settlement_offer(settlement_id: int, accept: bool) -> void:
	var msg = AnswerSettlementOfferCMSG.new()
	msg.SettlementId = settlement_id
	msg.Accept = accept
	ConnectionManager.send(msg)


## Makes the inn at [param counter_entity_id] the master's save point; answered with a fresh InnSMSG.
static func set_inn_save_point(counter_entity_id: int) -> void:
	var msg = SetInnSavePointCMSG.new()
	msg.CounterEntityId = counter_entity_id
	ConnectionManager.send(msg)


## Pays the inn to tend every bestia, at no more than [param expected_price].
static func tend_bestias(counter_entity_id: int, expected_price: int) -> void:
	var msg = TendBestiasCMSG.new()
	msg.CounterEntityId = counter_entity_id
	msg.ExpectedPrice = expected_price
	ConnectionManager.send(msg)
