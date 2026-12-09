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

use support::bot::{BEACON, card_from_hand, fire_against_earth, first_hunt as rules};
const VECTOR_PATH: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/vectors/first-match.json");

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
    let masters = fire_against_earth(&rules);
    // Each master only ever holds the other one's root.
    let roots = [masters[0].deck.root(), masters[1].deck.root()];

    let mut state = start(&rules, [40, 40], Seat::First);
    let mut steps = Vec::new();
    while state.outcome.is_none() {
        let seat = state.awaiting.seat();
        let master = &masters[seat as usize];
        let action = master.choose(&rules, &state);
        if let Some((position, card)) = card_from_hand(&action) {
            let reveal = master.deck.reveal(state.master(seat), position).unwrap();
            assert_eq!(reveal.card, card);
            assert!(reveal.is_under(&roots[seat as usize], 40));
        }
        state = step(&rules, &state, seat, &action).unwrap();
        steps.push(Step {
            seat,
            action,
            state_hash: hex(&state.hash()),
        });
        assert!(steps.len() < 5000, "the bots do not finish the match");
    }
    for (master, root) in masters.iter().zip(&roots) {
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
        deck_sizes: [40, 40],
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
