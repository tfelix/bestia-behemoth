class_name PostRequests

## Letters, parcels and post offices.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Sends a letter by pigeon. Answered by a LetterSentSMSG, or an OperationError when it cannot go.
static func send_letter(recipient_name: String, subject: String, body: String) -> void:
	var msg = SendLetterCMSG.new()
	msg.RecipientName = recipient_name
	msg.Subject = subject
	msg.Body = body
	ConnectionManager.send(msg)


## Asks for the played master's mailbox. Answered by a LettersSMSG.
static func request_letters() -> void:
	ConnectionManager.send(RequestLettersCMSG.new())


static func read_letter(letter_id: int) -> void:
	var msg = ReadLetterCMSG.new()
	msg.LetterId = letter_id
	ConnectionManager.send(msg)


## Throws a letter away. Answered by a LettersSMSG.
static func delete_letter(letter_id: int) -> void:
	var msg = DeleteLetterCMSG.new()
	msg.LetterId = letter_id
	ConnectionManager.send(msg)


## Pays in toward the office's next level and works on it, or stops. Answered by a PostOfficeOpenSMSG.
static func upgrade_office(postmaster_entity_id: int) -> void:
	var msg = UpgradeOfficeCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	ConnectionManager.send(msg)


## Answered by a PostOfficeOpenSMSG that names the new home office.
static func set_home_post_office(postmaster_entity_id: int) -> void:
	var msg = SetHomePostOfficeCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	ConnectionManager.send(msg)


## Weighs a parcel. Answered by a ParcelQuoteSMSG, or an OperationError when it cannot go.
static func quote_parcel(
	postmaster_entity_id: int, recipient_name: String, player_item_ids: Array[int], amounts: Array[int], gold: int
) -> void:
	var msg = QuoteParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.RecipientName = recipient_name
	msg.PlayerItemIds.assign(player_item_ids)
	msg.Amounts.assign(amounts)
	msg.Gold = gold
	ConnectionManager.send(msg)


## Answered by a ParcelSentSMSG, or an OperationError when it cannot go.
static func send_parcel(
	postmaster_entity_id: int,
	recipient_name: String,
	player_item_ids: Array[int],
	amounts: Array[int],
	coach_only: bool,
	gold: int,
	cod_price: int,
) -> void:
	var msg = SendParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.RecipientName = recipient_name
	msg.PlayerItemIds.assign(player_item_ids)
	msg.Amounts.assign(amounts)
	msg.CoachOnly = coach_only
	msg.Gold = gold
	msg.CodPrice = cod_price
	ConnectionManager.send(msg)


## Takes the lines [param slot_ids] of a parcel, or all of them, as far as the bag allows. Answered by a ParcelsSMSG.
static func collect_parcel(postmaster_entity_id: int, parcel_id: int, slot_ids: Array[int] = []) -> void:
	var msg = CollectParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	msg.SlotIds.assign(slot_ids)
	ConnectionManager.send(msg)


## Puts parcels for one office into a sealed mail sack. Answered by a RouteBoardSMSG, or an OperationError.
static func take_parcels(postmaster_entity_id: int, parcel_ids: Array[int]) -> void:
	var msg = TakeParcelsCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelIds.assign(parcel_ids)
	ConnectionManager.send(msg)


## Answered by a ParcelsSMSG.
static func refuse_parcel(postmaster_entity_id: int, parcel_id: int) -> void:
	var msg = RefuseParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	ConnectionManager.send(msg)


## Without [param confirm] answered by a ParcelQuoteSMSG naming the parcel; with it by a ParcelsSMSG.
static func forward_parcel(postmaster_entity_id: int, parcel_id: int, confirm: bool) -> void:
	var msg = ForwardParcelCMSG.new()
	msg.PostmasterEntityId = postmaster_entity_id
	msg.ParcelId = parcel_id
	msg.Confirm = confirm
	ConnectionManager.send(msg)
