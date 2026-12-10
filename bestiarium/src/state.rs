use crate::card::CardId;
use crate::element::Mana;
use serde::{Deserialize, Serialize};
use sha2::{Digest as _, Sha256};
use std::collections::{BTreeMap, BTreeSet};

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Seat {
    First,
    Second,
}

impl Seat {
    pub fn other(self) -> Seat {
        match self {
            Seat::First => Seat::Second,
            Seat::Second => Seat::First,
        }
    }
}

/// A card on the field.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(transparent)]
pub struct FieldId(pub u32);

/// A spell on the chain.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(transparent)]
pub struct SpellId(pub u32);

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Phase {
    Dawn,
    FirstMain,
    Attack,
    Guard,
    SecondMain,
    Dusk,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Target {
    Master(Seat),
    Bestia(FieldId),
    /// A Relic or a Sigil on the field.
    Fixture(FieldId),
    Spell(SpellId),
}

/// Whose action the game waits for, and which kind.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Awaiting {
    /// Before the first turn: keep the start hand, or take a new one.
    Mulligan(Seat),
    Initiative(Seat),
    Attackers(Seat),
    Guards(Seat),
    Discard(Seat),
    /// At Dawn: pay for the first card in `upkeep_due`, or refuse.
    Upkeep(Seat),
    /// Show the next card that an effect moved from the deck to the grave.
    Mill(Seat),
    /// Put the top cards of the own deck in an order.
    Arrange(Seat),
}

impl Awaiting {
    pub fn seat(self) -> Seat {
        match self {
            Awaiting::Mulligan(seat)
            | Awaiting::Initiative(seat)
            | Awaiting::Attackers(seat)
            | Awaiting::Guards(seat)
            | Awaiting::Discard(seat)
            | Awaiting::Upkeep(seat)
            | Awaiting::Mill(seat)
            | Awaiting::Arrange(seat) => seat,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Outcome {
    Won(Seat),
    Draw,
}

/// What both masters know about one master. Hand and deck are only counted: a card gets a face
/// when its owner plays it. A card in the hand is named by its draw number: 0 for the first card
/// this master drew in the match, 1 for the next.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct MasterState {
    pub health: i32,
    pub mana: Mana,
    pub deck_size: u32,
    pub hand_size: u32,
    /// Cards drawn so far. The hand holds the draw numbers below this that were not played yet.
    pub drawn: u32,
    pub played_positions: BTreeSet<u32>,
    /// Every time the deck was shuffled again during the match, oldest first.
    pub reshuffles: Vec<Reshuffle>,
    pub grave: Vec<CardId>,
    /// Cards that left the match.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub banished: Vec<CardId>,
    pub wellspring_played: bool,
    pub drew_from_empty_deck: bool,
    /// Draw numbers of cards that left the deck for the grave and still need a face.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub to_mill: Vec<u32>,
    /// How many cards on top of the deck the master may still look at and put back.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub to_arrange: u32,
    /// Draws that took another card than the next one of the deck order, because the master
    /// arranged the deck: each took the place of the draw number it maps to.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub arranged: BTreeMap<u32, u32>,
    /// The places the next draws take, once the master arranged the deck. Empty while the
    /// deck is still in its shuffled order.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub arranged_deck: Vec<u32>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Reshuffle {
    /// How many cards the master had drawn when the deck was shuffled.
    pub drawn_before: u32,
    /// The cards that went from the grave into the deck.
    pub returned: Vec<CardId>,
    /// A mulligan: the hand went back too. No card has left hand or deck by then, so the new
    /// order holds every card of the deck.
    #[serde(default)]
    pub whole_deck: bool,
}

/// Where a drawn card was in the deck: the shuffle it was drawn after, 0 for the one before the
/// match, and its position in that deck order.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct DeckPlace {
    pub shuffle: u32,
    pub position: u32,
}

impl MasterState {
    /// How many cards of the deck order that reshuffle `number` replaced are missing in the new
    /// order, because the master drew them. Reshuffles count from 1.
    pub fn missing_after_reshuffle(&self, number: usize) -> u32 {
        let reshuffle = &self.reshuffles[number - 1];
        if reshuffle.whole_deck {
            return 0;
        }
        let first_draw_of_that_order = number
            .checked_sub(2)
            .map_or(0, |index| self.reshuffles[index].drawn_before);
        reshuffle.drawn_before - first_draw_of_that_order
    }

    /// The draw numbers of the cards in the hand.
    pub fn hand(&self) -> impl Iterator<Item = u32> + '_ {
        (0..self.drawn).filter(|draw_number| {
            !self.played_positions.contains(draw_number) && !self.to_mill.contains(draw_number)
        })
    }

    /// The top card leaves the deck and gets the next draw number.
    pub(crate) fn take_top_card(&mut self) -> u32 {
        let draw_number = self.drawn;
        if !self.arranged_deck.is_empty() {
            let place = self.arranged_deck.remove(0);
            if place != draw_number {
                self.arranged.insert(draw_number, place);
            }
        }
        self.deck_size -= 1;
        self.drawn += 1;
        draw_number
    }

    /// Takes the cards the master looked at out of the deck and puts them back: `top` in this
    /// order on the deck, `bottom` in this order under it. A number is how far below the top
    /// the card was.
    pub(crate) fn arrange_deck(&mut self, top: &[u32], bottom: &[u32]) {
        let shuffled_order = self.drawn..self.drawn + self.deck_size;
        let deck: Vec<u32> = match self.arranged_deck.is_empty() {
            true => shuffled_order.clone().collect(),
            false => std::mem::take(&mut self.arranged_deck),
        };
        let looked_at = top.len() + bottom.len();
        let place_of = |offset: &u32| deck[*offset as usize];
        let on_top = top.iter().map(place_of);
        let below = bottom.iter().map(place_of);
        let arranged: Vec<u32> = on_top
            .chain(deck[looked_at..].iter().copied())
            .chain(below)
            .collect();
        if !arranged.iter().copied().eq(shuffled_order) {
            self.arranged_deck = arranged;
        }
    }

    /// The deck is shuffled again: what the master arranged is gone.
    pub(crate) fn forget_arranged_deck(&mut self) {
        self.arranged_deck.clear();
        self.to_arrange = 0;
    }

    fn place_taken_by(&self, draw_number: u32) -> u32 {
        let still_in_deck = draw_number.checked_sub(self.drawn);
        let place = match still_in_deck {
            Some(below_top) => self.arranged_deck.get(below_top as usize),
            None => self.arranged.get(&draw_number),
        };
        place.copied().unwrap_or(draw_number)
    }

    pub fn deck_place(&self, draw_number: u32) -> DeckPlace {
        let earlier = self
            .reshuffles
            .iter()
            .take_while(|r| r.drawn_before <= draw_number);
        let shuffle = earlier.clone().count() as u32;
        let first_draw_of_shuffle = earlier.last().map_or(0, |r| r.drawn_before);
        DeckPlace {
            shuffle,
            position: self.place_taken_by(draw_number) - first_draw_of_shuffle,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct FieldCard {
    pub card: CardId,
    pub master: Seat,
    pub exhausted: bool,
    pub drowsy: bool,
    pub damage: i32,
    pub attack_bonus: i32,
    pub health_bonus: i32,
    /// Damaged by a Bestia with Venom: it dies even if the damage is small.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub venomed: bool,
    /// How often Regrow still saves it this turn.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub regrows: u32,
}

pub(crate) fn is_zero(number: &u32) -> bool {
    *number == 0
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Spell {
    pub id: SpellId,
    pub master: Seat,
    pub card: CardId,
    pub target: Option<Target>,
    /// Set when this is not the card itself but an ability of it: the ability's number on the
    /// card. A dispel cannot stop it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ability: Option<u32>,
    /// The card on the field whose ability this is.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub source: Option<FieldId>,
    /// The X the card was invoked with.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub x: u32,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Battle {
    pub attackers: Vec<FieldId>,
    /// Guards per guarded attacker, in the order the defender named them.
    pub guards: BTreeMap<FieldId, Vec<FieldId>>,
    /// Attackers that fight as a pack: the one behind, and the one in front of it. The guards
    /// of a pack are listed under the one in front, and it takes all their damage.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub packs: BTreeMap<FieldId, FieldId>,
}

/// The public state of a match. It holds no hidden card and no randomness.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct GameState {
    pub turn: u32,
    pub active: Seat,
    pub phase: Phase,
    pub awaiting: Awaiting,
    pub passes_in_a_row: u32,
    pub first: MasterState,
    pub second: MasterState,
    pub field: BTreeMap<FieldId, FieldCard>,
    /// The last spell happens first.
    pub chain: Vec<Spell>,
    pub battle: Battle,
    /// Cards of the active master that still ask for their upkeep this Dawn.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub upkeep_due: Vec<FieldId>,
    /// What the game waited for before a master had to mill or arrange cards.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub interrupted: Option<Awaiting>,
    pub next_id: u32,
    pub outcome: Option<Outcome>,
}

impl GameState {
    pub fn master(&self, seat: Seat) -> &MasterState {
        match seat {
            Seat::First => &self.first,
            Seat::Second => &self.second,
        }
    }

    pub(crate) fn master_mut(&mut self, seat: Seat) -> &mut MasterState {
        match seat {
            Seat::First => &mut self.first,
            Seat::Second => &mut self.second,
        }
    }

    /// Names this exact state. Two clients agree on a match as long as their hashes agree.
    pub fn hash(&self) -> [u8; 32] {
        let canonical = serde_json::to_vec(self).expect("a game state is always serializable");
        Sha256::digest(canonical).into()
    }

    pub(crate) fn fresh_id(&mut self) -> u32 {
        self.next_id += 1;
        self.next_id
    }
}
