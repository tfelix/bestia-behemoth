use crate::card::CardId;
use crate::commit::{CardReveal, Digest, ShuffledDeck};
use crate::state::MasterState;
use std::collections::BTreeSet;

/// A master's own deck through all shuffles of a match. The opponent only gets the roots.
pub struct PrivateDeck {
    secret: Digest,
    beacon: Vec<u8>,
    /// The deck order after each shuffle, oldest first.
    orders: Vec<ShuffledDeck>,
}

impl PrivateDeck {
    pub fn new(
        deck_list: &[CardId],
        secret: &Digest,
        opponent_public: &Digest,
        beacon: &[u8],
    ) -> Self {
        let first_order = ShuffledDeck::shuffle(deck_list, secret, opponent_public, beacon, 0);
        PrivateDeck {
            secret: *secret,
            beacon: beacon.to_vec(),
            orders: vec![first_order],
        }
    }

    /// The root of the newest deck order.
    pub fn root(&self) -> Digest {
        self.newest().root()
    }

    /// Shuffles again after the kernel recorded a reshuffle for `master`. `opponent_public` is
    /// the opponent's public value, as for the first order. The new order needs no fresh
    /// randomness: every card after a reshuffle is picked from the middle of the deck.
    pub fn reshuffle(&mut self, master: &MasterState, opponent_public: &Digest) {
        let number = self.orders.len();
        let contents = contents_after_reshuffle(master, number, self.newest().order());
        let order = ShuffledDeck::shuffle(
            &contents,
            &self.secret,
            opponent_public,
            &self.beacon,
            number as u32,
        );
        self.orders.push(order);
    }

    /// The cards `master` holds, each with its draw number.
    pub fn hand(&self, master: &MasterState) -> Vec<(u32, CardId)> {
        master
            .hand()
            .filter_map(|draw_number| Some((draw_number, self.drawn_card(master, draw_number)?)))
            .collect()
    }

    /// The card `master` drew as number `draw_number`, without the proof of [`reveal`](Self::reveal).
    pub fn drawn_card(&self, master: &MasterState, draw_number: u32) -> Option<CardId> {
        let place = master.deck_place(draw_number)?;
        self.orders
            .get(place.shuffle as usize)?
            .card_at(place.position)
    }

    /// The proof for the card `master` drew as number `draw_number`.
    pub fn reveal(&self, master: &MasterState, draw_number: u32) -> Option<CardReveal> {
        let place = master.deck_place(draw_number)?;
        self.orders
            .get(place.shuffle as usize)?
            .reveal(place.position)
    }

    /// The card at `place` of the current deck order of `master`.
    pub fn card_at_place(&self, master: &MasterState, place: u32) -> Option<CardId> {
        let place = master.place_in_current_order(place);
        self.orders
            .get(place.shuffle as usize)?
            .card_at(place.position)
    }

    fn newest(&self) -> &ShuffledDeck {
        self.orders
            .last()
            .expect("a private deck starts with one order")
    }
}

/// The cards in the deck right after reshuffle `number` (1 is the first one in the match): what
/// was left of the order before it, and the cards that came back from the grave. After a
/// mulligan nothing is missing, so it is the whole order before it.
pub(super) fn contents_after_reshuffle(
    master: &MasterState,
    number: usize,
    order_before: &[CardId],
) -> Vec<CardId> {
    let reshuffle = &master.reshuffles[number - 1];
    let first_draw = match number.checked_sub(2) {
        Some(index) => master.reshuffles[index].drawn_before,
        None => 0,
    };
    let drawn_places: BTreeSet<u32> = (first_draw..reshuffle.drawn_before)
        .filter(|_| !reshuffle.whole_deck)
        .filter_map(|draw_number| Some(master.deck_place(draw_number)?.position))
        .collect();
    let left = (0..)
        .zip(order_before)
        .filter(|(place, _)| !drawn_places.contains(place));
    let left = left.map(|(_, card)| card);
    left.chain(&reshuffle.returned).copied().collect()
}
