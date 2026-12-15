//! The referee as a WebAssembly module for the game server. The server passes the entries of
//! both masters through it and only has to act on the verdict. One module holds many matches,
//! each under an id the server chooses.

use bestiarium::rules::RuleSet;
use bestiarium::state::Seat;
use bestiarium::transcript::{Bytes, ClockRules, Entry, MatchSetup, Referee};
use serde::Deserialize;
use serde_json::{Value, json};
use std::cell::RefCell;
use std::collections::BTreeMap;
use std::sync::OnceLock;

const RULES_JSON: &[u8] = include_bytes!("../../../rules/first-hunt.json");

thread_local! {
    static MATCHES: RefCell<BTreeMap<u64, Referee<'static>>> = const { RefCell::new(BTreeMap::new()) };
}

fn rules() -> &'static RuleSet {
    static RULES: OnceLock<RuleSet> = OnceLock::new();
    RULES.get_or_init(|| RuleSet::from_json(RULES_JSON).expect("the built-in rules are valid"))
}

/// Every request with a time carries it in `now`, in milliseconds on the server's clock.
#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
enum Request {
    /// Which rules this module referees.
    Rules,
    Open {
        id: u64,
        setup: MatchSetup,
        beacon: Bytes<32>,
        clock: ClockRules,
        now: u64,
    },
    /// An entry that arrived from a master.
    Receive { id: u64, entry: Entry, now: u64 },
    /// Asks without an entry, for example when a deadline has passed.
    Verdict { id: u64, now: u64 },
    /// Forgets the match. The server stores the entries first if it wants the evidence.
    Close { id: u64 },
}

pub fn answer(request: &str) -> String {
    match serde_json::from_str(request) {
        Ok(request) => MATCHES.with_borrow_mut(|matches| handle(matches, request)),
        Err(error) => json!({ "error": error.to_string() }),
    }
    .to_string()
}

bestiarium_abi::export_json_call!(answer);

fn handle(matches: &mut BTreeMap<u64, Referee<'static>>, request: Request) -> Value {
    let unknown = || json!({ "error": "no match with this id is open" });
    match request {
        Request::Rules => json!({ "name": rules().name, "hash": Bytes(rules().hash()) }),
        Request::Open {
            id,
            setup,
            beacon,
            clock,
            now,
        } => {
            if setup.rules_hash.0 != rules().hash() {
                return json!({ "error": "the setup names other rules than this module has" });
            }
            if matches.contains_key(&id) {
                return json!({ "error": "a match with this id is already open" });
            }
            let referee =
                matches
                    .entry(id)
                    .or_insert(Referee::new(rules(), setup, &beacon.0, clock, now));
            status(referee, now)
        }
        Request::Receive { id, entry, now } => {
            let Some(referee) = matches.get_mut(&id) else {
                return unknown();
            };
            let refused = referee.receive(entry, now).err();
            let mut answer = status(referee, now);
            answer["refused"] = json!(refused);
            answer
        }
        Request::Verdict { id, now } => matches
            .get_mut(&id)
            .map_or_else(unknown, |r| status(r, now)),
        Request::Close { id } => match matches.remove(&id) {
            Some(_) => json!({ "closed": id }),
            None => unknown(),
        },
    }
}

/// `result` is set once the match has ended, however it ended.
fn status(referee: &mut Referee, now: u64) -> Value {
    let verdict = referee.verdict(now);
    json!({
        "verdict": verdict,
        "result": verdict.outcome(),
        "entries": referee.entries().len(),
        "time_left_ms": {
            "first": referee.time_left_ms(Seat::First, now),
            "second": referee.time_left_ms(Seat::Second, now),
        },
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const RECORDED_MATCH: &str = include_str!("../../../vectors/first-signed-match.json");
    const START: u64 = 1_000;

    fn ask(request: Value) -> Value {
        serde_json::from_str(&answer(&request.to_string())).unwrap()
    }

    fn open(id: u64, recorded: &Value) -> Value {
        ask(json!({
            "op": "open", "id": id, "now": START,
            "setup": recorded["setup"], "beacon": recorded["beacon"],
            "clock": { "bank_ms": 60_000, "increment_ms": 5_000 },
        }))
    }

    fn recorded() -> Value {
        serde_json::from_str(RECORDED_MATCH).unwrap()
    }

    #[test]
    fn the_recorded_match_ends_with_its_result() {
        let recorded = recorded();
        let opened = open(1, &recorded);
        assert_eq!(opened["verdict"]["running"]["awaited"], "first");
        assert_eq!(opened["verdict"]["running"]["deadline_ms"], START + 60_000);

        let mut last = opened;
        for entry in recorded["entries"].as_array().unwrap() {
            assert!(last["result"].is_null());
            last = ask(json!({ "op": "receive", "id": 1, "entry": entry, "now": START + 10 }));
            assert!(last["refused"].is_null(), "{last}");
        }
        assert_eq!(last["verdict"]["finished"], recorded["outcome"]);
        assert_eq!(last["result"], recorded["outcome"]);
        assert_eq!(
            last["entries"],
            recorded["entries"].as_array().unwrap().len()
        );
        assert_eq!(
            ask(json!({ "op": "close", "id": 1 })),
            json!({ "closed": 1 })
        );
        assert!(
            ask(json!({ "op": "verdict", "id": 1, "now": START }))
                .get("error")
                .is_some()
        );
    }

    #[test]
    fn a_silent_master_times_out_and_matches_do_not_share_a_clock() {
        let recorded = recorded();
        open(2, &recorded);
        open(3, &recorded);
        let first_entry = &recorded["entries"][0];
        ask(json!({ "op": "receive", "id": 3, "entry": first_entry, "now": START + 50_000 }));

        let late = START + 60_000;
        let silent = ask(json!({ "op": "verdict", "id": 2, "now": late }));
        assert_eq!(silent["verdict"], json!({ "timed_out": "first" }));
        assert_eq!(silent["result"], json!({ "won": "second" }));
        assert_eq!(silent["time_left_ms"]["first"], 0);

        let answered = ask(json!({ "op": "verdict", "id": 3, "now": late }));
        assert_eq!(answered["verdict"]["running"]["awaited"], "second");
    }

    #[test]
    fn an_entry_out_of_order_is_refused_and_a_broken_request_is_an_error() {
        let recorded = recorded();
        open(4, &recorded);
        let second_entry = &recorded["entries"][1];
        let answer = ask(json!({ "op": "receive", "id": 4, "entry": second_entry, "now": START }));
        assert_eq!(answer["refused"], "does_not_follow");
        assert_eq!(answer["entries"], 0);

        assert!(
            ask(json!({ "op": "receive", "id": 4 }))
                .get("error")
                .is_some()
        );
        assert!(open(4, &recorded).get("error").is_some());
        let mut other_rules = recorded.clone();
        other_rules["setup"]["rules_hash"] = json!("00".repeat(32));
        assert!(open(5, &other_rules).get("error").is_some());
    }

    #[test]
    fn the_module_names_its_rules() {
        let answer = ask(json!({ "op": "rules" }));
        assert_eq!(answer["name"], "First Hunt");
        assert_eq!(answer["hash"], recorded()["setup"]["rules_hash"]);
    }
}
