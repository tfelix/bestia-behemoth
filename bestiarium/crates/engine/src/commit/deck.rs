use super::hash::{Digest, commitment, tagged};
use super::merkle;
use super::shuffle::{shuffle, shuffle_seed};
use crate::card::CardId;
use serde::{Deserialize, Serialize};

/// A master's own shuffled deck. Only its [`root`](Self::root) goes to the opponent.
pub struct ShuffledDeck {
    order: Vec<CardId>,
    salts: Vec<Digest>,
    tree: merkle::Tree,
}

/// One deck position shown to the opponent, with the proof that it is under the committed root.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct CardReveal {
    pub position: u32,
    pub card: CardId,
    pub salt: Digest,
    pub path: Vec<Digest>,
}

impl ShuffledDeck {
    /// Shuffles `deck_list`. Each position gets a salt that follows from `secret`, so that revealing
    /// the secret after the match lets the opponent rebuild the whole tree.
    pub fn shuffle(
        deck_list: &[CardId],
        secret: &Digest,
        opponent_value: &Digest,
        beacon: &[u8],
        shuffle_number: u32,
    ) -> Self {
        let seed = shuffle_seed(secret, opponent_value, beacon, shuffle_number);
        let order = shuffle(deck_list, &seed);
        let salts: Vec<Digest> = (0..order.len() as u32)
            .map(|position| {
                tagged(
                    "bestiarium/position-salt",
                    &[
                        secret,
                        &shuffle_number.to_be_bytes(),
                        &position.to_be_bytes(),
                    ],
                )
            })
            .collect();
        let leaves = (0..)
            .zip(order.iter().zip(&salts))
            .map(|(position, (&card, salt))| leaf(position, card, salt))
            .collect();
        ShuffledDeck {
            tree: merkle::Tree::over(leaves),
            order,
            salts,
        }
    }

    pub fn root(&self) -> Digest {
        self.tree.root()
    }

    pub fn order(&self) -> &[CardId] {
        &self.order
    }

    pub fn card_at(&self, position: u32) -> Option<CardId> {
        self.order.get(position as usize).copied()
    }

    pub fn reveal(&self, position: u32) -> Option<CardReveal> {
        let index = position as usize;
        Some(CardReveal {
            position,
            card: *self.order.get(index)?,
            salt: self.salts[index],
            path: self.tree.path(index),
        })
    }
}

impl CardReveal {
    pub fn is_under(&self, root: &Digest, deck_size: u32) -> bool {
        let leaf = leaf(self.position, self.card, &self.salt);
        merkle::root_from_path(leaf, self.position as usize, deck_size as usize, &self.path)
            == Some(*root)
    }
}

/// The check after the match: did the master commit to exactly the shuffle that the revealed
/// secret gives for the revealed deck list?
pub fn is_honest_shuffle(
    committed_root: &Digest,
    deck_list: &[CardId],
    revealed_secret: &Digest,
    opponent_value: &Digest,
    beacon: &[u8],
    shuffle_number: u32,
) -> bool {
    let rebuilt = ShuffledDeck::shuffle(
        deck_list,
        revealed_secret,
        opponent_value,
        beacon,
        shuffle_number,
    );
    rebuilt.root() == *committed_root
}

/// Commits to the cards of a deck, whatever their order.
pub fn deck_list_commitment(deck_list: &[CardId], salt: &Digest) -> Digest {
    let mut sorted = deck_list.to_vec();
    sorted.sort();
    let bytes: Vec<u8> = sorted
        .iter()
        .flat_map(|card| card.0.to_be_bytes())
        .collect();
    commitment(&bytes, salt)
}

// The salt keeps a hidden position hidden: a deck has few different cards, so without it the
// opponent could hash every card id and compare.
fn leaf(position: u32, card: CardId, salt: &Digest) -> Digest {
    tagged(
        "bestiarium/merkle-leaf",
        &[&position.to_be_bytes(), &card.0.to_be_bytes(), salt],
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    const SECRET: Digest = [1; 32];
    const OPPONENT_PUBLIC: Digest = [2; 32];
    const BEACON: &[u8] = b"drand round 100";

    fn deck_list() -> Vec<CardId> {
        (0..40).map(|i| CardId(i % 10)).collect()
    }

    fn shuffled() -> ShuffledDeck {
        ShuffledDeck::shuffle(&deck_list(), &SECRET, &OPPONENT_PUBLIC, BEACON, 0)
    }

    #[test]
    fn every_revealed_position_is_under_the_root() {
        let deck = shuffled();
        let root = deck.root();
        for position in 0..40 {
            let reveal = deck.reveal(position).unwrap();
            assert_eq!(Some(reveal.card), deck.card_at(position));
            assert!(reveal.is_under(&root, 40));
        }
        assert_eq!(deck.reveal(40), None);
    }

    #[test]
    fn a_reveal_with_another_card_or_position_fails() {
        let deck = shuffled();
        let root = deck.root();
        let honest = deck.reveal(5).unwrap();

        let other_card = CardReveal {
            card: CardId(honest.card.0 + 1),
            ..honest.clone()
        };
        assert!(!other_card.is_under(&root, 40));

        let other_position = CardReveal {
            position: 6,
            ..honest
        };
        assert!(!other_position.is_under(&root, 40));
    }

    #[test]
    fn equal_cards_at_two_positions_have_different_leaves() {
        let deck = shuffled();
        let leaves: Vec<Digest> = (0..)
            .zip(deck.order.iter().zip(&deck.salts))
            .map(|(position, (&card, salt))| leaf(position, card, salt))
            .collect();
        let mut unique = leaves.clone();
        unique.sort();
        unique.dedup();
        assert_eq!(unique.len(), leaves.len());
    }

    #[test]
    fn the_revealed_secret_proves_the_shuffle() {
        let root = shuffled().root();
        let honest = |list: &[CardId], secret: &Digest, number| {
            is_honest_shuffle(&root, list, secret, &OPPONENT_PUBLIC, BEACON, number)
        };
        assert!(honest(&deck_list(), &SECRET, 0));
        assert!(!honest(&deck_list(), &[9; 32], 0));
        assert!(!honest(&deck_list(), &SECRET, 1));

        let mut stacked = deck_list();
        stacked[0] = CardId(9);
        assert!(!honest(&stacked, &SECRET, 0));
    }
}
