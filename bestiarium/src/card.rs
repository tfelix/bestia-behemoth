use crate::element::{Element, Mana};
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(transparent)]
pub struct CardId(pub u32);

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct CardDef {
    pub id: CardId,
    pub name: String,
    #[serde(default, skip_serializing_if = "Mana::is_empty")]
    pub cost: Mana,
    /// The master also pays X mana of any element and chooses X when invoking the card.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub x: bool,
    /// What a card on the field asks of its master at every Dawn.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub upkeep: Option<Upkeep>,
    #[serde(flatten)]
    pub kind: CardKind,
}

/// At the Dawn of its master the card costs mana. A master who does not pay gets the `or`
/// effects. Without such effects the card is buried.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Upkeep {
    pub cost: Mana,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub or: Vec<Effect>,
}

/// A number on a card: fixed, or the X its master paid when invoking it.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(untagged)]
pub enum Amount {
    Fixed(i32),
    X(XWord),
}

/// Written as `"x"` in the card file.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum XWord {
    X,
}

impl Amount {
    pub fn value(self, x: i32) -> i32 {
        match self {
            Amount::Fixed(number) => number,
            Amount::X(_) => x,
        }
    }

    pub fn is_x(self) -> bool {
        matches!(self, Amount::X(_))
    }
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum CardKind {
    /// Stays on the field and is exhausted for one mana of its element.
    Wellspring { element: Element },
    /// Stays on the field, attacks and guards.
    Bestia {
        attack: i32,
        health: i32,
        #[serde(default, skip_serializing_if = "BTreeSet::is_empty")]
        keywords: BTreeSet<Keyword>,
        /// Happens when the Bestia enters the field.
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        played: Vec<Effect>,
        /// Happens when the Bestia goes from the field to the grave.
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        died: Vec<Effect>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        abilities: Vec<Ability>,
    },
    /// Invoked whenever its master holds the initiative.
    Quick { effects: Vec<Effect> },
    /// Invoked only in the master's own main phase, on an empty chain.
    Ritual { effects: Vec<Effect> },
    /// An object that stays on the field. It does not fight: it changes the game while it is
    /// there. By convention it costs mana of any element.
    Relic {
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        lasting: Vec<Lasting>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        abilities: Vec<Ability>,
    },
    /// A spell that stays on the field. The engine treats it like a Relic. By convention it
    /// costs mana of its element.
    Sigil {
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        lasting: Vec<Lasting>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        abilities: Vec<Ability>,
    },
}

/// Something a card on the field does when its master pays for it. The master may use it
/// whenever a Quick could be invoked, and it waits on the chain like a spell.
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Ability {
    #[serde(default, skip_serializing_if = "Mana::is_empty")]
    pub cost: Mana,
    /// Using it exhausts the card, so it works once per turn and not on a drowsy Bestia.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub exhaust: bool,
    /// Using it puts the card into the grave.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub sacrifice: bool,
    pub effects: Vec<Effect>,
}

/// The aim a master must choose a target for, if these effects have one.
pub fn chosen_aim(effects: &[Effect]) -> Option<Aim> {
    effects
        .iter()
        .filter_map(Effect::aim)
        .find(|aim| aim.is_chosen())
}

/// What a Relic or Sigil does for as long as it is on the field.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Lasting {
    Boost { attack: i32, health: i32, to: Side },
    Grant { keyword: Keyword, to: Side },
}

/// Whose Bestias a lasting effect reaches, seen from the master of the card.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Side {
    Own,
    Enemy,
    All,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Keyword {
    /// Can only be guarded by a Bestia with Soaring or Skyguard.
    Soaring,
    Skyguard,
    /// Deals its battle damage before Bestias without Pounce.
    Pounce,
    /// Battle damage beyond what kills its guards hits the defending master.
    Overrun,
    /// Attacking does not exhaust it.
    Watchful,
    /// Is not drowsy in the turn it enters the field.
    Eager,
    /// Cannot attack.
    Rooted,
    /// May be invoked whenever a Quick could be.
    Ambush,
    /// A Bestia it damages is destroyed.
    Venom,
    /// Its master gains health equal to the damage it deals.
    Leech,
    /// Enemy spells and abilities cannot target it.
    Warded,
    /// No spell or ability can target it.
    Veiled,
    /// Damage and "destroy" do not kill it.
    Unbreakable,
    /// May attack as a pack with one other attacker.
    Pack,
    /// Needs at least this many guards to be guarded at all.
    Daunting(u32),
    /// Cannot be guarded while the defending master has a Wellspring of this element.
    Stride(Element),
    /// Cards of this element cannot damage, target or guard it.
    Immune(Element),
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Effect {
    Damage {
        amount: Amount,
        to: Aim,
    },
    GainHealth {
        amount: Amount,
    },
    Draw {
        count: Amount,
    },
    /// Mana for the master, to spend in this phase. Normal mana only pays the "any" part of
    /// a cost.
    Mana {
        element: Element,
        amount: u32,
    },
    /// Changes attack and health until the end of the turn.
    Pump {
        attack: i32,
        health: i32,
        to: Aim,
    },
    Destroy {
        to: Aim,
    },
    /// Like destroy, but nothing saves the card: not Unbreakable and not Regrow.
    Bury {
        to: Aim,
    },
    /// The card leaves the match. Nothing saves it, and its died effects do not happen.
    Banish {
        to: Aim,
    },
    /// The next time this turn the Bestia would die from damage or be destroyed, it stays:
    /// it loses its damage, becomes exhausted and leaves the battle.
    Regrow {
        to: Aim,
    },
    Exhaust {
        to: Aim,
    },
    /// Removes a spell from the chain before it happens.
    Dispel,
    /// The master's grave goes into the deck, and the deck is shuffled again.
    ReshuffleGrave,
    /// The top cards of a master's deck go to the grave.
    Mill {
        count: Amount,
        to: Aim,
    },
    /// The master puts the top cards of the own deck back in any order.
    Foresee {
        count: u32,
    },
}

/// What an effect hits. All but the two masters are chosen by the master who invokes the card.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Aim {
    /// A Bestia or a master.
    Any,
    Bestia,
    EnemyBestia,
    OwnBestia,
    /// A Relic or a Sigil.
    Fixture,
    /// One of the two masters.
    Master,
    /// The card on the field that has the effect or the ability. Not chosen.
    Itself,
    Spell,
    EnemyMaster,
    OwnMaster,
}

impl Aim {
    pub fn is_chosen(self) -> bool {
        !matches!(self, Aim::EnemyMaster | Aim::OwnMaster | Aim::Itself)
    }

    fn is_master(self) -> bool {
        matches!(self, Aim::Master | Aim::EnemyMaster | Aim::OwnMaster)
    }

    fn is_bestia(self) -> bool {
        matches!(
            self,
            Aim::Bestia | Aim::EnemyBestia | Aim::OwnBestia | Aim::Itself
        )
    }
}

impl Effect {
    /// True if the effect uses the X its card was invoked with.
    pub fn uses_x(&self) -> bool {
        match *self {
            Effect::Damage { amount, .. } | Effect::GainHealth { amount } => amount.is_x(),
            Effect::Draw { count } | Effect::Mill { count, .. } => count.is_x(),
            _ => false,
        }
    }

    pub fn is_mana(&self) -> bool {
        matches!(self, Effect::Mana { .. })
    }

    pub fn aim(&self) -> Option<Aim> {
        match *self {
            Effect::Damage { to, .. }
            | Effect::Pump { to, .. }
            | Effect::Destroy { to }
            | Effect::Bury { to }
            | Effect::Banish { to }
            | Effect::Regrow { to }
            | Effect::Mill { to, .. }
            | Effect::Exhaust { to } => Some(to),
            Effect::Dispel => Some(Aim::Spell),
            Effect::GainHealth { .. }
            | Effect::Draw { .. }
            | Effect::Mana { .. }
            | Effect::Foresee { .. }
            | Effect::ReshuffleGrave => None,
        }
    }

    pub fn has_sensible_aim(&self) -> bool {
        match *self {
            Effect::Damage { to, .. } => !matches!(to, Aim::Spell | Aim::Fixture | Aim::Itself),
            Effect::Pump { to, .. } | Effect::Exhaust { to } | Effect::Regrow { to } => {
                to.is_bestia()
            }
            Effect::Destroy { to } | Effect::Bury { to } | Effect::Banish { to } => {
                to.is_bestia() || to == Aim::Fixture
            }
            Effect::Mill { to, .. } => to.is_master(),
            Effect::Dispel
            | Effect::Foresee { .. }
            | Effect::GainHealth { .. }
            | Effect::Draw { .. }
            | Effect::Mana { .. }
            | Effect::ReshuffleGrave => true,
        }
    }
}

impl CardDef {
    pub fn effects(&self) -> &[Effect] {
        match &self.kind {
            CardKind::Wellspring { .. } | CardKind::Relic { .. } | CardKind::Sigil { .. } => &[],
            CardKind::Bestia { played, .. } => played,
            CardKind::Quick { effects } | CardKind::Ritual { effects } => effects,
        }
    }

    /// The aim the invoking master must choose a target for, if the card has one.
    pub fn chosen_aim(&self) -> Option<Aim> {
        chosen_aim(self.effects())
    }

    pub fn has_keyword(&self, keyword: Keyword) -> bool {
        self.keywords().any(|own| own == keyword)
    }

    pub fn keywords(&self) -> impl Iterator<Item = Keyword> + '_ {
        let keywords = match &self.kind {
            CardKind::Bestia { keywords, .. } => Some(keywords),
            _ => None,
        };
        keywords.into_iter().flatten().copied()
    }

    /// The element a card belongs to: the one of its Wellspring, or the one it costs. A card
    /// that costs only mana of any element has none.
    pub fn element(&self) -> Option<Element> {
        if let CardKind::Wellspring { element } = self.kind {
            return Some(element);
        }
        let mut paid_elements = self.cost.iter().map(|(element, _)| element);
        paid_elements.find(|&element| element != Element::Normal)
    }

    pub fn is_bestia(&self) -> bool {
        matches!(self.kind, CardKind::Bestia { .. })
    }

    /// A Relic or a Sigil.
    pub fn is_fixture(&self) -> bool {
        matches!(self.kind, CardKind::Relic { .. } | CardKind::Sigil { .. })
    }

    pub fn abilities(&self) -> &[Ability] {
        match &self.kind {
            CardKind::Bestia { abilities, .. }
            | CardKind::Relic { abilities, .. }
            | CardKind::Sigil { abilities, .. } => abilities,
            _ => &[],
        }
    }

    pub fn lasting(&self) -> &[Lasting] {
        match &self.kind {
            CardKind::Relic { lasting, .. } | CardKind::Sigil { lasting, .. } => lasting,
            _ => &[],
        }
    }
}
