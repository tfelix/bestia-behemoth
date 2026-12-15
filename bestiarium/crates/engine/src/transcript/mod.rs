//! The signed messages of a match. Both masters keep the same [`MatchLog`], and a referee who
//! gets the entries later can replay them and [`judge`] the match without trusting either side.

mod bytes;
mod entry;
mod log;
mod private_deck;
mod referee;

pub use bytes::Bytes;
pub use entry::{Entry, MasterKey, MatchSetup, Message};
pub use log::{Expected, Fault, Judgement, MatchLog, NotEvidence, Rejected, judge};
pub use private_deck::PrivateDeck;
pub use referee::{ClockRules, Referee, Refused, Verdict};
