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
}

impl Awaiting {
    pub fn seat(self) -> Seat {
        match self {
            Awaiting::Mulligan(seat)
            | Awaiting::Initiative(seat)
            | Awaiting::Attackers(seat)
            | Awaiting::Guards(seat)
            | Awaiting::Discard(seat)
            | Awaiting::Upkeep(seat) => seat,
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

    pub fn deck_place(&self, draw_number: u32) -> DeckPlace {
        let earlier = self
            .reshuffles
            .iter()
            .take_while(|r| r.drawn_before <= draw_number);
        let shuffle = earlier.clone().count() as u32;
        let first_draw_of_shuffle = earlier.last().map_or(0, |r| r.drawn_before);
        DeckPlace {
            shuffle,
            position: draw_number - first_draw_of_shuffle,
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
