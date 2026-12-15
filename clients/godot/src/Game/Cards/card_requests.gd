class_name CardRequests

## Card albums, decks and card matches.
##
## Static senders only: every reply arrives through [method ConnectionManager.on].


static func open_card_album(album_player_item_id: int) -> void:
	var msg = OpenCardAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	ConnectionManager.send(msg)


static func put_cards_in_album(album_player_item_id: int, card_player_item_ids: Array[int]) -> void:
	var msg = PutCardsInAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	msg.CardPlayerItemIds = card_player_item_ids
	ConnectionManager.send(msg)


static func take_cards_from_album(album_player_item_id: int, card_unique_ids: Array[int]) -> void:
	var msg = TakeCardsFromAlbumCMSG.new()
	msg.AlbumPlayerItemId = album_player_item_id
	msg.CardUniqueIds = card_unique_ids
	ConnectionManager.send(msg)


## Answered with a CardDecksSMSG.
static func get_card_decks() -> void:
	ConnectionManager.send(GetCardDecksCMSG.new())


## Saves a deck by its copies per rules card id; [param deck_id] 0 makes a new one. Answered with a CardDecksSMSG.
static func save_card_deck(deck_id: int, deck_name: String, cards: Dictionary[int, int]) -> void:
	var msg = SaveCardDeckCMSG.new()
	msg.DeckId = deck_id
	msg.Name = deck_name
	msg.Cards = cards
	ConnectionManager.send(msg)


static func delete_card_deck(deck_id: int) -> void:
	var msg = DeleteCardDeckCMSG.new()
	msg.DeckId = deck_id
	ConnectionManager.send(msg)


## Answered with a CardMatchChallengeSMSG to the target, or an operation error.
static func challenge_card_match(target_entity_id: int, deck_id: int) -> void:
	var msg = ChallengeCardMatchCMSG.new()
	msg.TargetEntityId = target_entity_id
	msg.DeckId = deck_id
	ConnectionManager.send(msg)


## An accept is answered with the first CardMatchViewSMSG; a decline with nothing.
static func answer_card_match(match_id: int, accept: bool, deck_id: int) -> void:
	var msg = AnswerCardMatchCMSG.new()
	msg.MatchId = match_id
	msg.Accept = accept
	msg.DeckId = deck_id
	ConnectionManager.send(msg)


## A blank move of [param kind] in a card match, for the caller to fill in and pass to [method send_card_action].
static func card_action(match_id: int, kind: String) -> Object:
	var action = CardMatchActionCMSG.new()
	action.MatchId = match_id
	action.Kind = kind
	return action


## Answered with a CardMatchViewSMSG.
static func send_card_action(action: Object) -> void:
	ConnectionManager.send(action)
