//! Effects that touch cards nobody has seen yet: drawing from the middle of a deck, milling
//! and arranging the top of a deck.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::card::CardId;
use bestiarium::kernel::step;
use bestiarium::state::{Awaiting, Phase, Pick, Seat::*};
use bestiarium::transcript::{Bytes, PrivateDeck};
use std::collections::BTreeSet;
use support::*;

/// The table right after the second master drew at its first Dawn, before the pick.
fn waiting_for_the_first_pick() -> Table {
    let mut table = Table::new();
    table.skip_to(Phase::Dusk);
    table.idle();
    table.state = table.attempt(Second, Action::Pass).unwrap();
    table
}

#[test]
fn a_card_from_the_middle_of_the_deck_waits_for_the_opponents_random_value() {
    let mut table = waiting_for_the_first_pick();
    let drawer = table.state.master(Second);
    assert_eq!(table.state.awaiting, Awaiting::Pick(First));
    assert_eq!(drawer.to_pick, [Pick::Draw(7)]);
    assert_eq!(drawer.deck_place(7), None, "nobody knows the card yet");
    assert_eq!(
        table.attempt(Second, Action::Pass),
        Err(Illegal::NotYourMove)
    );

    table.give_picks();
    let place = table.state.master(Second).deck_place(7).unwrap();
    assert_eq!(place.shuffle, 0);
    assert!(
        (7..40).contains(&place.position),
        "the start hand left the middle"
    );
    assert!(!matches!(table.state.awaiting, Awaiting::Pick(_)));
}

#[test]
fn the_random_value_alone_decides_the_place() {
    let table = waiting_for_the_first_pick();
    let place_with = |value: u8| {
        let pick = Action::Pick {
            value: Bytes([value; 32]),
        };
        let picked = step(&table.rules, &table.state, First, &pick).unwrap();
        picked.master(Second).deck_place(7).unwrap().position
    };
    assert_eq!(place_with(1), place_with(1));
    let places: BTreeSet<u32> = (0..20).map(place_with).collect();
    assert!(places.len() > 5, "{places:?}");
}

#[test]
fn cards_under_the_deck_keep_their_order_once_the_middle_is_empty() {
    let mut table = Table::with_decks([10, 40]);
    table.skip_to(Phase::FirstMain);
    table.invoke(First, OMEN, None);
    table.both_pass();
    let looked_at = table.state.master(First).cards_to_arrange();
    assert_eq!(looked_at.len(), 3, "Omen looks at the whole deck");
    table.act(
        First,
        Action::Arrange {
            top: vec![],
            bottom: vec![2, 0, 1],
        },
    );

    let mut drawn_places = Vec::new();
    for draw_number in 7..10 {
        table.next_turn();
        table.next_turn();
        let place = table.state.master(First).deck_place(draw_number).unwrap();
        drawn_places.push(place.position);
    }
    assert_eq!(drawn_places, [looked_at[2], looked_at[0], looked_at[1]]);
}

#[test]
fn milled_cards_leave_the_deck_and_their_owner_shows_them() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, ERODE, None);
    table.both_pass();

    let victim = table.state.master(Second);
    assert_eq!((victim.deck_size, victim.hand_size), (31, 7));
    assert_eq!(victim.to_mill, [7, 8]);
    assert_eq!(table.state.awaiting, Awaiting::Mill(Second));
    assert_eq!(victim.hand().count(), 7, "a milled card is not in the hand");

    let wrong_card = Action::Mill {
        position: 8,
        card: GRUNT,
    };
    assert_eq!(table.attempt(Second, wrong_card), Err(Illegal::NotInHand));
    table.act(
        Second,
        Action::Mill {
            position: 7,
            card: GRUNT,
        },
    );
    table.act(
        Second,
        Action::Mill {
            position: 8,
            card: WALL,
        },
    );

    assert_eq!(table.state.master(Second).grave, [GRUNT, WALL]);
    assert_eq!(table.state.awaiting, Awaiting::Initiative(First));
}

#[test]
fn milling_an_empty_deck_does_not_lose_the_match() {
    let mut table = Table::with_decks([40, 8]);
    table.skip_to(Phase::FirstMain);
    table.invoke(First, ERODE, None);
    table.both_pass();
    table.idle();

    let victim = table.state.master(Second);
    assert_eq!((victim.deck_size, victim.grave.len()), (0, 1));
    assert_eq!(table.state.outcome, None);
}

#[test]
fn foresee_lets_the_master_put_cards_on_and_under_the_deck() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, OMEN, None);
    table.both_pass();
    assert_eq!(table.state.awaiting, Awaiting::Arrange(First));
    let looked_at = table.state.master(First).cards_to_arrange();
    assert_eq!(looked_at.len(), 3);

    for (top, bottom) in [
        (vec![0, 1], vec![]),
        (vec![0, 1], vec![1]),
        (vec![1, 2], vec![3]),
    ] {
        let arrange = Action::Arrange { top, bottom };
        assert_eq!(table.attempt(First, arrange), Err(Illegal::BadOrder));
    }
    table.act(
        First,
        Action::Arrange {
            top: vec![2, 0],
            bottom: vec![1],
        },
    );

    let master = table.state.master(First);
    assert_eq!(master.deck_top, [looked_at[2], looked_at[0]]);
    assert_eq!(
        master.deck_bottom,
        [looked_at[1]],
        "the card under the deck is drawn last"
    );
    assert_eq!(table.state.awaiting, Awaiting::Initiative(First));

    table.next_turn();
    table.next_turn();
    let place_of_next_draw = table.state.master(First).deck_place(7).unwrap().position;
    assert_eq!(place_of_next_draw, looked_at[2]);
}

#[test]
fn a_reshuffle_of_an_arranged_deck_keeps_exactly_the_cards_not_drawn() {
    let deck_list: Vec<CardId> = (0..40).map(|number| CardId(100 + number)).collect();
    let mut deck = PrivateDeck::new(&deck_list, &[1; 32], &[2; 32], b"beacon");

    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, OMEN, None);
    table.both_pass();
    table.act(
        First,
        Action::Arrange {
            top: vec![2],
            bottom: vec![1, 0],
        },
    );
    table.next_turn();
    table.next_turn();
    let master = table.state.master(First).clone();
    let drawn: Vec<CardId> = (0..master.drawn)
        .map(|draw| deck.reveal(&master, draw).unwrap().card)
        .collect();
    assert_eq!(master.drawn, 8);

    table.skip_to(Phase::FirstMain);
    table.invoke(First, RENEWAL, None);
    table.both_pass();
    let master = table.state.master(First).clone();
    deck.reshuffle(&master, &[3; 32]);

    let returned = master.reshuffles[0].returned.clone();
    let mut expected: Vec<CardId> = deck_list
        .iter()
        .filter(|card| !drawn.contains(card))
        .copied()
        .collect();
    expected.extend(returned);
    let first_place = master.reshuffles[0].drawn_before;
    let mut new_order: Vec<CardId> = (first_place..first_place + expected.len() as u32)
        .map(|place| deck.card_at_place(&master, place).unwrap())
        .collect();
    expected.sort();
    new_order.sort();
    assert_eq!(new_order, expected);
}
