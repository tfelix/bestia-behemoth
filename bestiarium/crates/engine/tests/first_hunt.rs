//! The First Hunt card set, played as a whole match between two simple bots. The match is the
//! conformance vector in `vectors/first-match.json`: another client that replays its actions
//! must reach the same state hashes. Write the file again with `BLESS=1 cargo test`.

mod support;

use bestiarium::action::Action;
use bestiarium::card::CardKind;
use bestiarium::commit::is_honest_shuffle;
use bestiarium::kernel::{start, step};
use bestiarium::state::{Outcome, Seat};
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

use support::bot::{BEACON, fire_against_earth, first_hunt as rules};
const VECTOR_PATH: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/../../vectors/first-match.json");

#[derive(Debug, PartialEq, Serialize, Deserialize)]
struct MatchVector {
    rules_hash: String,
    deck_sizes: [u32; 2],
    first: Seat,
    steps: Vec<Step>,
    outcome: Outcome,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
struct Step {
    seat: Seat,
    action: Action,
    state_hash: String,
}

#[test]
fn the_set_has_unique_names_and_six_wellsprings() {
    let rules = rules();
    let names: BTreeSet<&str> = rules.cards().map(|card| card.name.as_str()).collect();
    assert_eq!(names.len(), rules.cards().count());
    let wellsprings = rules
        .cards()
        .filter(|c| matches!(c.kind, CardKind::Wellspring { .. }));
    assert_eq!(wellsprings.count(), 6);
}

#[test]
fn two_bots_play_a_fair_match_that_equals_the_recorded_one() {
    let rules = rules();
    let mut masters = fire_against_earth(&rules);
    // Each master only ever holds the other one's roots: one per deck order.
    let mut roots = [vec![masters[0].deck.root()], vec![masters[1].deck.root()]];

    let deck_sizes = masters
        .each_ref()
        .map(|master| master.deck_list.len() as u32);
    let mut state = start(&rules, deck_sizes, Seat::First);
    let mut steps = Vec::new();
    while state.outcome.is_none() {
        let seat = state.awaiting.seat();
        let master = &masters[seat as usize];
        let action = master.choose(&rules, &state);
        if let Some((draw_number, card)) = action.shown_card() {
            let own_state = state.master(seat);
            let reveal = master.deck.reveal(own_state, draw_number).unwrap();
            let order = own_state.deck_place(draw_number).unwrap().shuffle as usize;
            assert_eq!(reveal.card, card);
            assert!(reveal.is_under(&roots[seat as usize][order], deck_sizes[seat as usize]));
        }
        state = step(&rules, &state, seat, &action).unwrap();
        // These decks only reshuffle for a mulligan. The opponent gives the fresh random value.
        if state.master(seat).reshuffles.len() == roots[seat as usize].len() {
            let link = masters[seat.other() as usize].chain.reveal_next().unwrap();
            let owner = &mut masters[seat as usize];
            owner.deck.reshuffle(state.master(seat), &link);
            roots[seat as usize].push(owner.deck.root());
        }
        steps.push(Step {
            seat,
            action,
            state_hash: hex(&state.hash()),
        });
        assert!(steps.len() < 5000, "the bots do not finish the match");
    }
    let first_roots = roots.iter().map(|of_master| &of_master[0]);
    for (master, root) in masters.iter().zip(first_roots) {
        let opponent_public = masters[master.seat.other() as usize].public;
        assert!(is_honest_shuffle(
            root,
            &master.deck_list,
            &master.secret,
            &opponent_public,
            BEACON,
            0
        ));
    }

    let played = MatchVector {
        rules_hash: hex(&rules.hash()),
        deck_sizes,
        first: Seat::First,
        steps,
        outcome: state.outcome.unwrap(),
    };
    if std::env::var_os("BLESS").is_some() {
        std::fs::write(
            VECTOR_PATH,
            serde_json::to_string_pretty(&played).unwrap() + "\n",
        )
        .unwrap();
    }
    assert_eq!(played, recorded_match());
}

/// What a foreign client does: no bot and no hidden cards, only the recorded actions.
#[test]
fn replaying_the_recorded_actions_reaches_every_recorded_state() {
    let rules = rules();
    let recorded = recorded_match();
    assert_eq!(
        recorded.rules_hash,
        hex(&rules.hash()),
        "the rules changed: bless a new match"
    );

    let mut state = start(&rules, recorded.deck_sizes, recorded.first);
    for (number, recorded_step) in recorded.steps.iter().enumerate() {
        state = step(&rules, &state, recorded_step.seat, &recorded_step.action).unwrap();
        assert_eq!(
            hex(&state.hash()),
            recorded_step.state_hash,
            "step {number}"
        );
    }
    assert_eq!(state.outcome, Some(recorded.outcome));
}

fn recorded_match() -> MatchVector {
    serde_json::from_slice(&std::fs::read(VECTOR_PATH).unwrap()).unwrap()
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|byte| format!("{byte:02x}")).collect()
}

#[test]
fn a_first_hunt_deck_needs_sixty_cards_and_at_most_four_copies() {
    let rules = rules();
    let id_of = |name: &str| rules.cards().find(|card| card.name == name).unwrap().id;
    let (spring, pup) = (id_of("Ember Vent"), id_of("Cinderpup"));
    let mut deck = vec![spring; 55];
    deck.extend([pup; 4]);
    assert!(!rules.is_legal_deck(&deck), "59 cards");
    deck.push(spring);
    assert!(rules.is_legal_deck(&deck), "60 cards");
    deck.push(pup);
    assert!(!rules.is_legal_deck(&deck), "a fifth copy");
    assert!(
        rules.is_legal_deck(&[spring; 60]),
        "Wellsprings have no limit"
    );
}
