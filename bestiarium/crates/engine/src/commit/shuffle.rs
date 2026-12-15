use super::hash::{Digest, tagged};
use crate::card::CardId;

/// The seed of one shuffle. The owner cannot pick a good deck order by trying secrets, because the
/// opponent's value and the beacon are only known after the owner committed to `own_secret`.
/// `shuffle_number` counts the shuffles of this deck in the match, starting at 0. The opponent's
/// value is the public value for shuffle 0 and a fresh hash chain link for each later one.
pub fn shuffle_seed(
    own_secret: &Digest,
    opponent_value: &Digest,
    beacon: &[u8],
    shuffle_number: u32,
) -> Digest {
    tagged(
        "bestiarium/shuffle-seed",
        &[
            own_secret,
            opponent_value,
            beacon,
            &shuffle_number.to_be_bytes(),
        ],
    )
}

/// The deck order for `seed`. The order in which `cards` is given does not matter.
pub fn shuffle(cards: &[CardId], seed: &Digest) -> Vec<CardId> {
    let mut order = cards.to_vec();
    order.sort();
    let mut random = RandomStream::new(seed);
    // Fisher-Yates, from the last position down.
    for last in (1..order.len()).rev() {
        let pick = random.below(last as u32 + 1) as usize;
        order.swap(last, pick);
    }
    order
}

/// The places of the cards a master takes from the middle of the own deck. `value` comes from
/// the opponent after the master's last move, so the master cannot know the places before.
pub(crate) struct Picks(RandomStream);

impl Picks {
    pub(crate) fn new(value: &Digest) -> Self {
        Picks(RandomStream::new(&tagged("bestiarium/pick", &[value])))
    }

    /// Which of `count` places the next card takes.
    pub(crate) fn next_index(&mut self, count: u32) -> u32 {
        self.0.below(count)
    }
}

/// Random numbers from a seed: block `n` is the hash of seed and `n`, read as eight `u32`.
struct RandomStream {
    seed: Digest,
    block: Digest,
    block_number: u64,
    words_used: usize,
}

const WORDS_PER_BLOCK: usize = 8;

impl RandomStream {
    fn new(seed: &Digest) -> Self {
        RandomStream {
            seed: *seed,
            block: [0; 32],
            block_number: 0,
            words_used: WORDS_PER_BLOCK,
        }
    }

    fn next_u32(&mut self) -> u32 {
        if self.words_used == WORDS_PER_BLOCK {
            self.block = tagged(
                "bestiarium/random-stream",
                &[&self.seed, &self.block_number.to_be_bytes()],
            );
            self.block_number += 1;
            self.words_used = 0;
        }
        let at = self.words_used * 4;
        self.words_used += 1;
        u32::from_be_bytes(self.block[at..at + 4].try_into().expect("4 bytes"))
    }

    /// A number in `0..bound` where each one is equally likely.
    fn below(&mut self, bound: u32) -> u32 {
        // Numbers under this would make the low results of `%` more likely, so they are skipped.
        let biased_below = bound.wrapping_neg() % bound;
        loop {
            let number = self.next_u32();
            if number >= biased_below {
                return number % bound;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn deck(size: u32) -> Vec<CardId> {
        (0..size).map(CardId).collect()
    }

    #[test]
    fn a_shuffle_keeps_every_card() {
        let mut shuffled = shuffle(&deck(40), &[3; 32]);
        assert_ne!(shuffled, deck(40));
        shuffled.sort();
        assert_eq!(shuffled, deck(40));
    }

    #[test]
    fn the_same_seed_gives_the_same_order_for_any_input_order() {
        let mut reversed = deck(40);
        reversed.reverse();
        assert_eq!(shuffle(&deck(40), &[3; 32]), shuffle(&reversed, &[3; 32]));
    }

    #[test]
    fn every_part_of_the_seed_changes_the_order() {
        let base = shuffle_seed(&[1; 32], &[2; 32], b"round 100", 0);
        for other in [
            shuffle_seed(&[9; 32], &[2; 32], b"round 100", 0),
            shuffle_seed(&[1; 32], &[9; 32], b"round 100", 0),
            shuffle_seed(&[1; 32], &[2; 32], b"round 101", 0),
            shuffle_seed(&[1; 32], &[2; 32], b"round 100", 1),
        ] {
            assert_ne!(shuffle(&deck(40), &base), shuffle(&deck(40), &other));
        }
    }

    /// Pins the algorithm: a client in another language must produce this exact order.
    #[test]
    fn the_order_for_a_known_seed_is_fixed() {
        let order: Vec<u32> = shuffle(&deck(8), &[0; 32]).iter().map(|c| c.0).collect();
        assert_eq!(order, KNOWN_ORDER);
    }

    const KNOWN_ORDER: [u32; 8] = [5, 7, 1, 4, 2, 3, 6, 0];

    #[test]
    fn small_bounds_are_hit_evenly() {
        let mut random = RandomStream::new(&[5; 32]);
        let mut hits = [0u32; 3];
        for _ in 0..3000 {
            hits[random.below(3) as usize] += 1;
        }
        assert!(
            hits.iter().all(|&count| (900..1100).contains(&count)),
            "{hits:?}"
        );
    }
}
