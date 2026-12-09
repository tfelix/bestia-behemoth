//! The engine as a WebAssembly module. The page sends one JSON request per call and gets one
//! JSON answer. Requests carry the page's time in milliseconds: the module has no clock. No binding generator is needed: three exported functions move the bytes.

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

fn answer(request: &str) -> Value {
    let request: Request = match serde_json::from_str(request) {
        Ok(request) => request,
        Err(error) => return json!({ "error": error.to_string() }),
    };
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

/// Memory for a request. The page writes the JSON there and passes it to [`call`].
#[unsafe(no_mangle)]
pub extern "C" fn alloc(len: usize) -> *mut u8 {
    Box::leak(vec![0u8; len].into_boxed_slice()).as_mut_ptr()
}

/// # Safety
/// `ptr` and `len` must come from [`alloc`] or from the answer of [`call`], and are used once.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn dealloc(ptr: *mut u8, len: usize) {
    drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(ptr, len)) });
}

/// Answers the request at `ptr`. The answer's address is in the high half of the result and its
/// length in the low half. The page frees both buffers with [`dealloc`].
///
/// # Safety
/// `ptr` and `len` must describe a buffer from [`alloc`] that holds UTF-8.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn call(ptr: *const u8, len: usize) -> u64 {
    let request = unsafe { std::slice::from_raw_parts(ptr, len) };
    let answer = answer(&String::from_utf8_lossy(request))
        .to_string()
        .into_bytes();
    let answer = Box::leak(answer.into_boxed_slice());
    ((answer.as_mut_ptr() as u64) << 32) | answer.len() as u64
}
