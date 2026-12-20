class_name PartyRequests

## The player's party.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


## Asks for our party's roster; answered with a PartyInfoSMSG, an empty one when we are in no party.
static func request_party_info() -> void:
	ConnectionManager.send(RequestPartyInfoCMSG.new())


## Founds a party with us as its owner. Answered with the roster, or an OperationError for a bad name.
static func create_party(party_name: String) -> void:
	var msg = CreatePartyCMSG.new()
	msg.PartyName = party_name
	ConnectionManager.send(msg)


## Invites the master named [param master_name]. We are told it went out with OperationSuccess.
static func invite_to_party(master_name: String) -> void:
	var msg = RequestPartyInvitationCMSG.new()
	msg.InvitedMasterName = master_name
	ConnectionManager.send(msg)


## Answers the prompt a PartyInvitationSMSG raised.
static func answer_party_invite(invitation_id: int, accept: bool) -> void:
	var msg: Variant
	if accept:
		msg = AcceptPartyInviteCMSG.new()
	else:
		msg = DeclinePartyInviteCMSG.new()
	msg.InvitationId = invitation_id
	ConnectionManager.send(msg)


## Leaves our party. The owner leaving disbands it, since there is no ownership transfer.
static func leave_party() -> void:
	ConnectionManager.send(LeavePartyCMSG.new())


## The owner removes the member playing [param master_id] from the party.
static func kick_party_member(master_id: int) -> void:
	var msg = RemovePartyMemberCMSG.new()
	msg.MemberMasterId = master_id
	ConnectionManager.send(msg)


## The owner picks Even share or Each take. Nothing is applied locally: the roster that answers it is.
static func set_party_exp_share(even_share: bool) -> void:
	var msg = SetPartyExpShareCMSG.new()
	msg.EvenShare = even_share
	ConnectionManager.send(msg)


## The owner picks Take turns or Party share. Nothing is applied locally: the roster that answers it is.
static func set_party_loot_share(take_turns: bool) -> void:
	var msg = SetPartyLootShareCMSG.new()
	msg.TakeTurns = take_turns
	ConnectionManager.send(msg)
