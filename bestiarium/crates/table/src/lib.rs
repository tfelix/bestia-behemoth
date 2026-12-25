//! The dealer as a WebAssembly module for the game server. The server holds no rules of its own:
//! it opens a [`Table`] per match, passes each master's action in and sends each master the
//! view the module gives for that master. One module holds many matches, each under an id the
//! server chooses.

use bestiarium::action::Action;
use bestiarium::card::CardId;
use bestiarium::rules::RuleSet;
use bestiarium::state::Seat;
use bestiarium::table::{SeatView, Table};
use bestiarium::transcript::{Bytes, ClockRules};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::cell::RefCell;
use std::collections::BTreeMap;
use std::sync::OnceLock;

const RULES_JSON: &[u8] = include_bytes!("../../../rules/first-hunt.json");

thread_local! {
    static TABLES: RefCell<BTreeMap<u64, Table<'static>>> = const { RefCell::new(BTreeMap::new()) };
}

fn rules() -> &'static RuleSet {
    static RULES: OnceLock<RuleSet> = OnceLock::new();
    RULES.get_or_init(|| RuleSet::from_json(RULES_JSON).expect("the built-in rules are valid"))
}

/// Every request with a time carries it in `now`, in milliseconds on the server's clock.
#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
enum Request {
    /// Which rules this module deals, with the id of every card.
    Rules,
    /// Why a deck cannot be played. No problems means it can.
    CheckDeck { deck: Vec<CardId> },
    /// `seed` must come from a secure random source: it decides the order of both decks.
    Open {
        id: u64,
        decks: [Vec<CardId>; 2],
        seed: Bytes<32>,
        clock: ClockRules,
        now: u64,
    },
    Act {
        id: u64,
        seat: Seat,
        action: Action,
        now: u64,
    },
    /// What `seat` may see, with the moves since its last view.
    View { id: u64, seat: Seat, now: u64 },
    /// Asks without an action, for example when a deadline has passed.
    Verdict { id: u64, now: u64 },
    /// Forgets the match.
    Close { id: u64 },
}

#[derive(Serialize)]
#[serde(untagged)]
enum Answer {
    Short(Value),
    /// Written straight to text: going through a [`Value`] first takes several times as long.
    View(Box<SeatView>),
}

pub fn answer(request: &str) -> String {
    let answer = match serde_json::from_str(request) {
        Ok(request) => TABLES.with_borrow_mut(|tables| handle(tables, request)),
        Err(error) => Answer::Short(json!({ "error": error.to_string() })),
    };
    serde_json::to_string(&answer).expect("an answer is always serializable")
}

bestiarium_abi::export_json_call!(answer);

fn handle(tables: &mut BTreeMap<u64, Table<'static>>, request: Request) -> Answer {
    let unknown = || json!({ "error": "no match with this id is open" });
    Answer::Short(match request {
        Request::Rules => {
            let cards: Vec<CardId> = rules().cards().map(|card| card.id).collect();
            json!({ "name": rules().name, "hash": Bytes(rules().hash()), "cards": cards })
        }
        Request::CheckDeck { deck } => json!({ "problems": rules().deck_problems(&deck) }),
        Request::Open {
            id,
            decks,
            seed,
            clock,
            now,
        } => {
            if tables.contains_key(&id) {
                return Answer::Short(json!({ "error": "a match with this id is already open" }));
            }
            let problems = decks.each_ref().map(|deck| rules().deck_problems(deck));
            if problems.iter().any(|problems| !problems.is_empty()) {
                return Answer::Short(
                    json!({ "error": "a deck cannot be played", "problems": problems }),
                );
            }
            let table = Table::open(rules(), decks, &seed.0, clock, now);
            let table = tables.entry(id).or_insert(table);
            json!({ "verdict": table.verdict() })
        }
        Request::Act {
            id,
            seat,
            action,
            now,
        } => {
            let Some(table) = tables.get_mut(&id) else {
                return Answer::Short(unknown());
            };
            let refused = table.act(seat, action, now).err();
            json!({ "verdict": table.verdict(), "refused": refused })
        }
        Request::View { id, seat, now } => match tables.get_mut(&id) {
            Some(table) => {
                table.tick(now);
                return Answer::View(Box::new(table.view(seat)));
            }
            None => unknown(),
        },
        Request::Verdict { id, now } => tables
            .get_mut(&id)
            .map_or_else(unknown, |table| json!({ "verdict": table.tick(now) })),
        Request::Close { id } => match tables.remove(&id) {
            Some(_) => json!({ "closed": id }),
            None => unknown(),
        },
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const START: u64 = 1_000;

    fn ask(request: Value) -> Value {
        serde_json::from_str(&answer(&request.to_string())).unwrap()
    }

    fn deck(wellspring: u32, cards: &[u32]) -> Vec<u32> {
        let mut deck = vec![wellspring; 60 - 4 * cards.len()];
        deck.extend(cards.iter().flat_map(|&card| [card; 4]));
        deck
    }

    fn open(id: u64) -> Value {
        let fire = deck(1, &[7, 8, 9, 10, 14, 74, 76, 78]);
        let earth = deck(3, &[26, 27, 28, 29, 31, 34, 141, 142]);
        ask(json!({
            "op": "open", "id": id, "now": START,
            "decks": [fire, earth], "seed": "07".repeat(32),
            "clock": { "bank_ms": 60_000, "increment_ms": 5_000 },
        }))
    }

    #[test]
    fn two_masters_play_through_the_module_and_each_sees_the_own_hand() {
        let opened = open(1);
        let awaited = opened["verdict"]["running"]["awaited"].clone();
        assert!(awaited.is_string(), "{opened}");

        let view = ask(json!({ "op": "view", "id": 1, "seat": awaited, "now": START }));
        assert_eq!(view["hand"].as_array().unwrap().len(), 7);
        assert_eq!(view["options"]["mulligan"], true);

        let kept =
            ask(json!({ "op": "act", "id": 1, "seat": awaited, "action": "keep", "now": START }));
        assert!(kept["refused"].is_null(), "{kept}");
        let other = if awaited == "first" {
            "second"
        } else {
            "first"
        };
        let view = ask(json!({ "op": "view", "id": 1, "seat": other, "now": START }));
        assert_eq!(view["moves"][0]["action"], "keep");

        let conceded =
            ask(json!({ "op": "act", "id": 1, "seat": other, "action": "concede", "now": START }));
        assert_eq!(conceded["verdict"]["finished"]["won"], awaited);
        assert_eq!(
            ask(json!({ "op": "close", "id": 1 })),
            json!({ "closed": 1 })
        );
    }

    #[test]
    fn a_refused_action_says_why() {
        let opened = open(2);
        let awaited = &opened["verdict"]["running"]["awaited"];
        let wrong = ask(json!({
            "op": "act", "id": 2, "seat": awaited, "now": START,
            "action": { "attack": { "attackers": [] } },
        }));
        assert!(wrong["refused"]["illegal"].is_string(), "{wrong}");
        assert!(wrong["verdict"]["running"].is_object());
    }

    #[test]
    fn a_silent_master_times_out() {
        let opened = open(3);
        let awaited = &opened["verdict"]["running"]["awaited"];
        let late = ask(json!({ "op": "verdict", "id": 3, "now": START + 60_000 }));
        assert_eq!(late["verdict"]["timed_out"], *awaited);
    }

    #[test]
    fn an_illegal_deck_or_a_used_id_is_not_opened() {
        open(4);
        assert!(open(4).get("error").is_some());
        let short = ask(json!({
            "op": "open", "id": 5, "now": START,
            "decks": [deck(1, &[7]), vec![1; 59]], "seed": "07".repeat(32),
            "clock": { "bank_ms": 60_000, "increment_ms": 5_000 },
        }));
        assert_eq!(
            short["problems"][1][0]["too_few_cards"],
            json!({ "cards": 59, "min": 60 })
        );
        assert!(
            ask(json!({ "op": "view", "id": 5, "seat": "first", "now": START }))
                .get("error")
                .is_some()
        );
    }

    #[test]
    fn a_deck_check_names_the_problems() {
        let fifth_copy = ask(json!({ "op": "check_deck", "deck": deck(1, &[7, 7]) }));
        assert_eq!(fifth_copy["problems"][0]["too_many_copies"]["copies"], 8);
        let legal = ask(json!({ "op": "check_deck", "deck": deck(1, &[7]) }));
        assert_eq!(legal["problems"], json!([]));
    }

    #[test]
    fn the_module_names_its_rules() {
        let answer = ask(json!({ "op": "rules" }));
        assert_eq!(answer["name"], "First Hunt");
        assert_eq!(answer["hash"], json!(Bytes(rules().hash())));
        assert_eq!(answer["cards"][0], 1);
        assert_eq!(
            answer["cards"].as_array().unwrap().len(),
            rules().cards().count()
        );
    }
}
