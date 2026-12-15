use super::bytes::Bytes;
use crate::action::Action;
use crate::card::CardId;
use crate::commit::{CardReveal, Digest, tagged};
use crate::state::Seat;
use ed25519_dalek::{Signature, Signer, SigningKey, Verifier, VerifyingKey};
use serde::{Deserialize, Serialize};

/// What two masters agree on before the first message. Its hash is the start of the chain, so no
/// message of one match fits into another.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct MatchSetup {
    pub rules_hash: Bytes<32>,
    pub first_key: Bytes<32>,
    pub second_key: Bytes<32>,
    pub deck_sizes: [u32; 2],
    /// The master who takes the first turn.
    pub starts: Seat,
    /// The beacon round both wait for. It must be newer than both `Commit` messages.
    pub beacon_round: u64,
}

impl MatchSetup {
    pub fn id(&self) -> Digest {
        tagged("bestiarium/match", &[&canonical_json(self)])
    }

    pub fn key_of(&self, seat: Seat) -> Bytes<32> {
        match seat {
            Seat::First => self.first_key,
            Seat::Second => self.second_key,
        }
    }
}

/// The messages of a match, in the order of its stages. In the stages before and after the play
/// the first seat sends before the second.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Message {
    /// Binds the master to a deck and to all random values, before the beacon is known.
    Commit {
        deck_list: Bytes<32>,
        secret: Bytes<32>,
        public_value: Bytes<32>,
        /// The end of the hash chain that feeds the opponent's picks.
        chain_end: Bytes<32>,
    },
    /// Opens the public value. The other master needs it for the own shuffle seed.
    RevealPublic { value: Bytes<32> },
    /// Commits to a deck order: once before the play, and again after each reshuffle.
    DeckRoot { root: Bytes<32> },
    /// The next link of the sender's hash chain: fresh randomness for the opponent's picks.
    ChainLink { value: Bytes<32> },
    /// A card from the hand comes with the proof of its deck position.
    Move {
        action: Action,
        reveal: Option<CardReveal>,
        /// The sender's next chain link, when the move makes the opponent take a card from the
        /// middle of the deck. It saves the `ChainLink` message that would follow.
        #[serde(default, skip_serializing_if = "Option::is_none")]
        link: Option<Bytes<32>>,
    },
    /// Opens the secret and the deck after the match, which proves the shuffle.
    Close {
        secret: Bytes<32>,
        deck_list: Vec<CardId>,
        deck_salt: Bytes<32>,
    },
}

/// One signed message. It names the entry before it, so a master cannot later deny or reorder
/// what was sent.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Entry {
    pub seat: Seat,
    pub previous: Bytes<32>,
    pub message: Message,
    pub signature: Bytes<64>,
}

impl Entry {
    pub fn hash(&self) -> Digest {
        tagged(
            "bestiarium/entry",
            &[&self.signed_digest(), &self.signature.0],
        )
    }

    pub(super) fn is_signed_by(&self, key: &Bytes<32>) -> bool {
        let Ok(key) = VerifyingKey::from_bytes(&key.0) else {
            return false;
        };
        let signature = Signature::from_bytes(&self.signature.0);
        key.verify(&self.signed_digest(), &signature).is_ok()
    }

    fn signed_digest(&self) -> Digest {
        signed_digest(self.seat, &self.previous.0, &self.message)
    }
}

fn signed_digest(seat: Seat, previous: &Digest, message: &Message) -> Digest {
    tagged(
        "bestiarium/signed-message",
        &[&canonical_json(&seat), previous, &canonical_json(message)],
    )
}

fn canonical_json(value: &impl Serialize) -> Vec<u8> {
    serde_json::to_vec(value).expect("protocol types are always serializable")
}

/// The signing key of one master for one match.
pub struct MasterKey(SigningKey);

impl MasterKey {
    pub fn from_seed(seed: &[u8; 32]) -> MasterKey {
        MasterKey(SigningKey::from_bytes(seed))
    }

    pub fn public(&self) -> Bytes<32> {
        Bytes(self.0.verifying_key().to_bytes())
    }

    pub fn sign(&self, seat: Seat, previous: &Digest, message: Message) -> Entry {
        let signature = self.0.sign(&signed_digest(seat, previous, &message));
        Entry {
            seat,
            previous: Bytes(*previous),
            message,
            signature: Bytes(signature.to_bytes()),
        }
    }
}
