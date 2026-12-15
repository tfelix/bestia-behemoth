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
    /// Give a fresh random value for the cards the other master takes from the middle of the
    /// deck. The value comes after the other master's last move, so that master cannot know
    /// the card before it is taken.
    Pick(Seat),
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
            | Awaiting::Arrange(seat)
            | Awaiting::Pick(seat) => seat,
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
    /// The place in the deck order each draw took, where it is not the draw number itself.
    /// Only the start hand takes the first places of the order: every later card comes from
    /// the top or the bottom of the deck, or is picked at random from its middle.
    #[serde(default, skip_serializing_if = "BTreeMap::is_empty")]
    pub places: BTreeMap<u32, u32>,
    /// Places the master put on top of the deck, the next one first. The master knows them.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub deck_top: Vec<u32>,
    /// Places the master put under the deck, the highest first.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub deck_bottom: Vec<u32>,
    /// Cards taken from the middle of the deck whose place still waits for a random value.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub to_pick: Vec<Pick>,
}

/// A card that leaves the middle of the deck at a random place.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Pick {
    /// The card with this draw number.
    Draw(u32),
    /// A card the master may look at, which goes to the end of the deck top.
    Top,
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

    /// The top card leaves the deck and gets the next draw number. The deck top goes first,
    /// then a random card of the middle, then the bottom.
    pub(crate) fn take_top_card(&mut self) -> u32 {
        let draw_number = self.drawn;
        if !self.deck_top.is_empty() {
            let place = self.deck_top.remove(0);
            self.take_place(draw_number, place);
        } else if self.middle_left() > 0 {
            self.to_pick.push(Pick::Draw(draw_number));
        } else {
            let place = self.deck_bottom.remove(0);
            self.take_place(draw_number, place);
        }
        self.deck_size -= 1;
        self.drawn += 1;
        draw_number
    }

    fn take_place(&mut self, draw_number: u32, place: u32) {
        if place != draw_number {
            self.places.insert(draw_number, place);
        }
    }

    /// The cards the master may look at come from the middle once the deck top is used up.
    pub(crate) fn pick_cards_to_arrange(&mut self) {
        let wanted = (self.to_arrange as usize).saturating_sub(self.deck_top.len());
        let pending_tops = self
            .to_pick
            .iter()
            .filter(|pick| **pick == Pick::Top)
            .count();
        let missing = wanted.saturating_sub(pending_tops);
        let from_middle = missing.min(self.middle_left() as usize);
        self.to_pick
            .extend(std::iter::repeat_n(Pick::Top, from_middle));
    }

    /// Gives each card in `to_pick` its place, in order. `next_index` turns a count of places
    /// into the index of the one to take.
    pub(crate) fn pick(&mut self, mut next_index: impl FnMut(u32) -> u32) {
        while let Some(&pick) = self.to_pick.first() {
            let middle = self.middle();
            let place = middle[next_index(middle.len() as u32) as usize];
            match pick {
                Pick::Draw(draw_number) => self.take_place(draw_number, place),
                Pick::Top => self.deck_top.push(place),
            }
            self.to_pick.remove(0);
        }
    }

    /// The places of the current deck order that are in the middle of the deck: not drawn,
    /// not on top and not under the deck.
    fn middle(&self) -> Vec<u32> {
        let first = self.first_draw_of_order();
        let drawn = (first..self.drawn).filter_map(|draw_number| self.place_taken_by(draw_number));
        let taken: BTreeSet<u32> = drawn
            .chain(self.deck_top.iter().copied())
            .chain(self.deck_bottom.iter().copied())
            .collect();
        (first..self.drawn + self.deck_size)
            .filter(|place| !taken.contains(place))
            .collect()
    }

    /// How many cards of the middle are not promised to a pick yet.
    fn middle_left(&self) -> u32 {
        self.middle().len() as u32 - self.to_pick.len() as u32
    }

    /// The cards the master may look at and put back, as places of the current order.
    pub fn cards_to_arrange(&self) -> Vec<u32> {
        let top = self.deck_top.iter();
        let bottom = self.middle_left() == 0 && self.to_pick.is_empty();
        let bottom = self.deck_bottom.iter().filter(|_| bottom);
        top.chain(bottom)
            .take(self.to_arrange as usize)
            .copied()
            .collect()
    }

    /// Takes the cards the master looked at out of the deck and puts them back: `top` in this
    /// order on the deck, `bottom` in this order under it. A number is how far below the top
    /// the card was.
    pub(crate) fn arrange_deck(&mut self, top: &[u32], bottom: &[u32]) {
        let looked_at = self.cards_to_arrange();
        let place_of = |offset: &u32| looked_at[*offset as usize];
        let on_top: Vec<u32> = top.iter().map(place_of).collect();
        let below: Vec<u32> = bottom.iter().map(place_of).collect();
        let untouched = |place: &u32| !looked_at.contains(place);
        let rest_of_top = self.deck_top.iter().copied().filter(untouched);
        self.deck_top = on_top.into_iter().chain(rest_of_top).collect();
        self.deck_bottom.retain(untouched);
        self.deck_bottom.extend(below);
    }

    /// The deck is shuffled again: its top and bottom are gone.
    pub(crate) fn forget_arranged_deck(&mut self) {
        self.deck_top.clear();
        self.deck_bottom.clear();
        self.to_arrange = 0;
    }

    fn first_draw_of_order(&self) -> u32 {
        self.reshuffles.last().map_or(0, |r| r.drawn_before)
    }

    /// The place the card with `draw_number` took, or none while it waits for its pick.
    fn place_taken_by(&self, draw_number: u32) -> Option<u32> {
        if self.to_pick.contains(&Pick::Draw(draw_number)) {
            return None;
        }
        Some(*self.places.get(&draw_number).unwrap_or(&draw_number))
    }

    /// Where the card with `draw_number` was in the deck, or none while it waits for its pick.
    pub fn deck_place(&self, draw_number: u32) -> Option<DeckPlace> {
        let earlier = self
            .reshuffles
            .iter()
            .take_while(|r| r.drawn_before <= draw_number);
        let shuffle = earlier.clone().count() as u32;
        let first_draw_of_shuffle = earlier.last().map_or(0, |r| r.drawn_before);
        Some(DeckPlace {
            shuffle,
            position: self.place_taken_by(draw_number)? - first_draw_of_shuffle,
        })
    }

    /// Where `place` of the current deck order is.
    pub fn place_in_current_order(&self, place: u32) -> DeckPlace {
        DeckPlace {
            shuffle: self.reshuffles.len() as u32,
            position: place - self.first_draw_of_order(),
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
