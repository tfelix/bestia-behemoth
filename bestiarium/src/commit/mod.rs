//! What a master commits to before and during a match, so that the other master can check each
//! played card at once and the whole shuffle after the match.

mod deck;
mod hash;
mod merkle;
mod shuffle;

pub use deck::{CardReveal, ShuffledDeck, is_honest_shuffle};
pub use hash::{Digest, commitment, hash_chain_end, is_next_chain_link};
pub use shuffle::{shuffle, shuffle_seed};
