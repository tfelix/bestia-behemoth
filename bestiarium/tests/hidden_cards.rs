//! Effects that touch cards nobody has seen yet: milling and arranging the top of a deck.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::card::CardId;
use bestiarium::state::{Awaiting, Phase, Seat::*};
use bestiarium::transcript::PrivateDeck;
use support::*;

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
    let place_of = |draw: u32| master.deck_place(draw).position;
    let next_places: Vec<u32> = (7..11).map(place_of).collect();
    assert_eq!(next_places, [9, 7, 10, 11]);
    assert_eq!(place_of(39), 8, "the card under the deck is drawn last");
    assert_eq!(table.state.awaiting, Awaiting::Initiative(First));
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
    let first_new_draw = master.reshuffles[0].drawn_before;
    let mut new_order: Vec<CardId> = (first_new_draw..first_new_draw + expected.len() as u32)
        .map(|draw| deck.reveal(&master, draw).unwrap().card)
        .collect();
    expected.sort();
    new_order.sort();
    assert_eq!(new_order, expected);
}
