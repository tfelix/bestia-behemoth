use crate::card::CardId;
use crate::state::{FieldId, Target};
use crate::transcript::Bytes;
use serde::{Deserialize, Serialize};

/// One move of a master. A card from the hand is named by its deck position and its face.
/// The kernel takes the face as given: the proof that it is at that position is checked with
/// [`CardReveal::is_under`](crate::commit::CardReveal::is_under).
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Action {
    /// Keep the start hand.
    Keep,
    /// Shuffle the start hand into the deck and draw one card fewer.
    Mulligan,
    Pass,
    /// Exhaust an own Wellspring for one mana. Unspent mana is lost when the phase ends.
    Channel {
        source: FieldId,
    },
    PlayWellspring {
        position: u32,
        card: CardId,
    },
    Invoke {
        position: u32,
        card: CardId,
        target: Option<Target>,
        /// For a card with X in its cost: the X the master pays.
        #[serde(default, skip_serializing_if = "crate::state::is_zero")]
        x: u32,
    },
    /// Use ability number `ability` of an own card on the field.
    Activate {
        source: FieldId,
        ability: u32,
        target: Option<Target>,
    },
    /// Before the attack: two own Bestias will attack as a pack. One of them needs the Pack
    /// keyword. A guard stops both, and `front` takes all the damage of the guards.
    FormPack {
        front: FieldId,
        behind: FieldId,
    },
    Attack {
        attackers: Vec<FieldId>,
    },
    Guard {
        guards: Vec<GuardOrder>,
    },
    Discard {
        position: u32,
        card: CardId,
    },
    /// The fresh random value that gives the cards the other master takes from the middle of
    /// the deck their places. In a log it is the next link of the master's hash chain.
    Pick {
        value: Bytes<32>,
    },
    /// Show the face of the next card an effect moved from the deck to the grave.
    Mill {
        position: u32,
        card: CardId,
    },
    /// Put the cards the master may look at back: `top` on the deck, so the next draw takes
    /// `top[0]`, and `bottom` under the deck. A number is how far below the top the card was.
    Arrange {
        top: Vec<u32>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        bottom: Vec<u32>,
    },
    /// Pay the upkeep of the card that asks for it.
    PayUpkeep,
    /// Do not pay: the card's "or" happens.
    SkipUpkeep,
    Concede,
}

impl Action {
    /// The card this action shows, with its draw number. The owner proves it with a
    /// [`CardReveal`](crate::commit::CardReveal).
    pub fn shown_card(&self) -> Option<(u32, CardId)> {
        match *self {
            Action::PlayWellspring { position, card }
            | Action::Invoke { position, card, .. }
            | Action::Discard { position, card }
            | Action::Mill { position, card } => Some((position, card)),
            _ => None,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct GuardOrder {
    pub guard: FieldId,
    pub attacker: FieldId,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Illegal {
    GameOver,
    NotYourMove,
    /// The game waits for another kind of action.
    NotAwaited,
    UnknownCard,
    NotInHand,
    WrongCardKind,
    WrongTime,
    CannotPay,
    BadTarget,
    /// An X for a card without X in its cost.
    BadX,
    /// Not an order of the cards the master may arrange.
    BadOrder,
    BadSource,
    BadAttacker(FieldId),
    BadGuard(FieldId),
}
