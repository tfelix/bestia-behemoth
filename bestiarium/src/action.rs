use crate::card::CardId;
use crate::state::{FieldId, Target};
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
    /// Pay the upkeep of the card that asks for it.
    PayUpkeep,
    /// Do not pay: the card's "or" happens.
    SkipUpkeep,
    Concede,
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
    BadSource,
    BadAttacker(FieldId),
    BadGuard(FieldId),
}
