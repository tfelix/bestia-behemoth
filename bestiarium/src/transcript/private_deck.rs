use crate::card::CardId;
use crate::commit::{CardReveal, Digest, ShuffledDeck};
use crate::state::MasterState;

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

    /// Shuffles again after the kernel recorded a reshuffle for `master`. `opponent_link` is the
    /// hash chain link the opponent revealed for it.
    pub fn reshuffle(&mut self, master: &MasterState, opponent_link: &Digest) {
        let number = self.orders.len();
        let contents = contents_after_reshuffle(master, number, self.newest().order());
        let order = ShuffledDeck::shuffle(
            &contents,
            &self.secret,
            opponent_link,
            &self.beacon,
            number as u32,
        );
        self.orders.push(order);
    }

    /// The cards `master` holds, each with its draw number.
    pub fn hand(&self, master: &MasterState) -> Vec<(u32, CardId)> {
        (0..master.drawn)
            .filter(|draw_number| !master.played_positions.contains(draw_number))
            .filter_map(|draw_number| Some((draw_number, self.reveal(master, draw_number)?.card)))
            .collect()
    }

    /// The proof for the card `master` drew as number `draw_number`.
    pub fn reveal(&self, master: &MasterState, draw_number: u32) -> Option<CardReveal> {
        let place = master.deck_place(draw_number);
        self.orders
            .get(place.shuffle as usize)?
            .reveal(place.position)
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
    let drawn_from_it = master.missing_after_reshuffle(number) as usize;
    let left = order_before.get(drawn_from_it..).unwrap_or(&[]);
    let returned = &master.reshuffles[number - 1].returned;
    left.iter().chain(returned).copied().collect()
}
