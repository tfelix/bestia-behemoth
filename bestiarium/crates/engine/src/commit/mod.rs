//! What a master commits to before and during a match, so that the other master can check each
//! played card at once and the whole shuffle after the match.

mod deck;
mod hash;
mod merkle;
mod shuffle;

pub use deck::{CardReveal, ShuffledDeck, deck_list_commitment, is_honest_shuffle};
pub(crate) use hash::tagged;
pub use hash::{Digest, HashChain, commitment, is_next_chain_link, seal};
pub(crate) use shuffle::Picks;
pub use shuffle::{shuffle, shuffle_seed};
