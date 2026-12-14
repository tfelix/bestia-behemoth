//! A match dealt by one host for two masters, as the game server plays it.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::card::CardId;
use bestiarium::rules::RuleSet;
use bestiarium::state::{Outcome, Seat};
use bestiarium::table::{Refusal, Table};
use bestiarium::transcript::{ClockRules, Verdict};
use serde_json::Value;
use std::collections::BTreeSet;
use support::bot::{fire_against_earth, first_hunt};

const START: u64 = 1_000;
const CLOCK: ClockRules = ClockRules {
    bank_ms: 600_000,
    increment_ms: 15_000,
};

fn open(rules: &RuleSet) -> Table<'_> {
    let decks = fire_against_earth(rules).map(|master| master.deck_list);
    Table::open(rules, decks, b"a table seed", CLOCK, START)
}

/// The action of the simple opponent, with the face of a shown card blanked out: a master
/// names a hand card by its draw number only.
fn bot_action_without_face(table: &Table, seat: Seat) -> Action {
    let wrong = CardId(1);
    match table.bot_action(seat) {
        Action::PlayWellspring { position, .. } => Action::PlayWellspring {
            position,
            card: wrong,
        },
        Action::Invoke {
            position,
            target,
            x,
            ..
        } => Action::Invoke {
            position,
            card: wrong,
            target,
            x,
        },
        Action::Discard { position, .. } => Action::Discard {
            position,
            card: wrong,
        },
        other => other,
    }
}

#[test]
fn two_masters_play_a_whole_match_by_draw_numbers_only() {
    let rules = first_hunt();
    let mut table = open(&rules);
    for _ in 0..5000 {
        let Some(seat) = table.awaited() else {
            break;
        };
        let action = bot_action_without_face(&table, seat);
        table.act(seat, action, START).unwrap();
    }
    assert!(matches!(table.verdict(), Verdict::Finished(_)));
}

#[test]
fn a_master_never_sees_a_card_of_the_opponents_hand() {
    let rules = first_hunt();
    let decks = fire_against_earth(&rules).map(|master| master.deck_list);
    let only_second: BTreeSet<CardId> = decks[1]
        .iter()
        .filter(|card| !decks[0].contains(card))
        .copied()
        .collect();
    let mut table = open(&rules);
    assert!(!table.hand(Seat::Second).is_empty());

    let view = serde_json::to_value(table.view(Seat::First)).unwrap();
    let mut seen = Vec::new();
    cards_named_in(&view, &mut seen);
    assert!(!seen.is_empty(), "the own hand is named");
    assert!(seen.iter().all(|card| !only_second.contains(card)));
}

fn cards_named_in(value: &Value, cards: &mut Vec<CardId>) {
    match value {
        Value::Object(fields) => {
            for (key, field) in fields {
                if key == "card"
                    && let Some(id) = field.as_u64()
                {
                    cards.push(CardId(id as u32));
                }
                cards_named_in(field, cards);
            }
        }
        Value::Array(items) => items.iter().for_each(|item| cards_named_in(item, cards)),
        _ => {}
    }
}

#[test]
fn each_master_sees_every_move_once() {
    let rules = first_hunt();
    let mut table = open(&rules);
    table.view(Seat::First);
    table.view(Seat::Second);

    let seat = table.awaited().unwrap();
    let action = table.bot_action(seat);
    table.act(seat, action.clone(), START).unwrap();
    let opponent_view = table.view(seat.other());
    assert_eq!(
        opponent_view.moves.first().map(|m| &m.action),
        Some(&action)
    );
    assert!(table.view(seat.other()).moves.is_empty());
}

#[test]
fn an_action_out_of_turn_or_against_the_rules_changes_nothing() {
    let rules = first_hunt();
    let mut table = open(&rules);
    let seat = table.awaited().unwrap();
    let entries = table.entries().len();

    let pass = table.act(seat.other(), Action::Pass, START);
    assert_eq!(pass, Err(Refusal::NotYourMove));
    let attack = table.act(seat, Action::Attack { attackers: vec![] }, START);
    assert!(matches!(attack, Err(Refusal::Illegal(_))));
    let not_drawn = Action::Discard {
        position: 59,
        card: CardId(1),
    };
    let discard = table.act(seat, not_drawn, START);
    assert_eq!(discard, Err(Refusal::Illegal(Illegal::NotInHand)));
    assert_eq!(table.entries().len(), entries);
}

#[test]
fn the_master_who_is_not_awaited_may_concede() {
    let rules = first_hunt();
    let mut table = open(&rules);
    let waiting = table.awaited().unwrap().other();
    table.act(waiting, Action::Concede, START).unwrap();
    assert_eq!(
        table.verdict(),
        Verdict::Finished(Outcome::Won(waiting.other()))
    );
    let late = table.act(waiting.other(), Action::Pass, START);
    assert_eq!(late, Err(Refusal::MatchIsOver));
}

#[test]
fn the_awaited_master_loses_when_the_time_runs_out() {
    let rules = first_hunt();
    let mut table = open(&rules);
    let awaited = table.awaited().unwrap();
    let running = table.tick(START + CLOCK.bank_ms - 1);
    assert!(matches!(running, Verdict::Running { .. }));
    assert_eq!(
        table.tick(START + CLOCK.bank_ms),
        Verdict::TimedOut(awaited)
    );
    assert_eq!(table.view(awaited).clock.running, None);
}
