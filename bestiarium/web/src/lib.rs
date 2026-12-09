//! The engine as a WebAssembly module. The page sends one JSON request per call and gets one
//! JSON answer. Requests carry the page's time in milliseconds: the module has no clock.

mod options;
mod session;

use serde::Deserialize;
use serde_json::{Value, json};
use session::Session;
use std::cell::RefCell;

thread_local! {
    static SESSION: RefCell<Option<Session>> = const { RefCell::new(None) };
}

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
enum Request {
    Rules,
    NewGame {
        seed: String,
        decks: [bestiarium::element::Element; 2],
        now: u64,
    },
    Act {
        action: bestiarium::action::Action,
        now: u64,
    },
    /// Asks the referee for the time. The page sends it when a deadline has passed.
    Tick {
        now: u64,
    },
}

fn answer(request: &str) -> String {
    match serde_json::from_str(request) {
        Ok(request) => handle(request),
        Err(error) => json!({ "error": error.to_string() }),
    }
    .to_string()
}

fn handle(request: Request) -> Value {
    SESSION.with_borrow_mut(|session| match request {
        Request::Rules => session::rules_json(),
        Request::NewGame { seed, decks, now } => {
            session.insert(Session::new(&seed, decks, now)).view()
        }
        Request::Act { action, now } => match session {
            Some(session) => session.act(action, now),
            None => json!({ "error": "no game was started" }),
        },
        Request::Tick { now } => match session {
            Some(session) => session.tick(now),
            None => json!({ "error": "no game was started" }),
        },
    })
}

bestiarium_abi::export_json_call!(answer);
