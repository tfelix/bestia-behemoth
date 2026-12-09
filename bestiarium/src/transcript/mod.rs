//! The signed messages of a match. Both masters keep the same [`MatchLog`], and a referee who
//! gets the entries later can replay them and [`judge`] the match without trusting either side.

mod bytes;
mod entry;
mod log;

pub use bytes::Bytes;
pub use entry::{Entry, MasterKey, MatchSetup, Message};
pub use log::{Fault, Judgement, MatchLog, NotEvidence, Rejected, judge};
