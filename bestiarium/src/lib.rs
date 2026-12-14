//! Rules engine of the Bestiarium card game. Pure logic, no I/O: every client that runs this code
//! with the same rules and the same actions reaches the same state.
#![forbid(unsafe_code)]
#![deny(clippy::float_arithmetic, clippy::disallowed_types)]

pub mod action;
mod battle;
pub mod bot;
pub mod card;
pub mod commit;
mod effect;
pub mod element;
pub mod kernel;
pub mod options;
pub mod rules;
pub mod state;
pub mod table;
pub mod text;
pub mod transcript;
