//! A master that plays the First Hunt set with simple choices, and its side of the commitments.

use bestiarium::action::{Action, GuardOrder};
use bestiarium::card::{Aim, CardDef, CardId, CardKind, Effect};
use bestiarium::commit::{Digest, ShuffledDeck};
use bestiarium::kernel::step;
use bestiarium::rules::RuleSet;
use bestiarium::state::{Awaiting, FieldId, GameState, Phase, Seat, Target};

pub const RULES_JSON: &[u8] = include_bytes!("../../rules/first-hunt.json");
pub const BEACON: &[u8] = b"test beacon round 1";

pub fn first_hunt() -> RuleSet {
    RuleSet::from_json(RULES_JSON).unwrap()
}

/// The fire master in the first seat against the earth master in the second.
pub fn fire_against_earth(rules: &RuleSet) -> [Master; 2] {
    [
        Master::new(rules, Seat::First, "Ember Vent", FIRE_DECK),
        Master::new(rules, Seat::Second, "Old Grove", EARTH_DECK),
    ]
}

pub const FIRE_DECK: &[&str] = &[
    "Cinderpup",
    "Sulphur Imp",
    "Salamander",
    "Flamestripe",
    "Magmaslug",
    "Cinder Bolt",
];
pub const EARTH_DECK: &[&str] = &[
    "Sproutling",
    "Burrow Boar",
    "Conehurler",
    "Mossback Stag",
    "Hill Ogre",
    "Rootsurge",
];

/// One side of the table: its secrets, its shuffled deck and a simple way to pick an action.
pub struct Master {
    pub seat: Seat,
    pub deck_list: Vec<CardId>,
    pub secret: Digest,
    pub public: Digest,
    pub deck: ShuffledDeck,
}

impl Master {
    /// A deck of 16 wellsprings and 4 copies of each named card.
    pub fn new(rules: &RuleSet, seat: Seat, wellspring: &str, cards: &[&str]) -> Master {
        let id_of = |name: &str| rules.cards().find(|card| card.name == name).unwrap().id;
        let mut deck_list = vec![id_of(wellspring); 16];
        for name in cards {
            deck_list.extend([id_of(name); 4]);
        }
        assert!(rules.is_legal_deck(&deck_list));

        let own = seat as u8 + 1;
        let (secret, public) = ([own; 32], [own + 10; 32]);
        let opponent_public = [seat.other() as u8 + 11; 32];
        let deck = ShuffledDeck::shuffle(&deck_list, &secret, &opponent_public, BEACON, 0);
        Master {
            seat,
            deck_list,
            secret,
            public,
            deck,
        }
    }

    fn hand(&self, state: &GameState) -> Vec<(u32, CardId)> {
        let me = state.master(self.seat);
        (0..me.drawn)
            .filter(|position| !me.played_positions.contains(position))
            .map(|position| (position, self.deck.card_at(position).unwrap()))
            .collect()
    }

    pub fn choose(&self, rules: &RuleSet, state: &GameState) -> Action {
        match state.awaiting {
            Awaiting::Initiative(_) => self.first_main_action(rules, state).unwrap_or(Action::Pass),
            Awaiting::Attackers(_) => Action::Attack {
                attackers: state
                    .field
                    .keys()
                    .copied()
                    .filter(|&id| {
                        self.is_legal(
                            rules,
                            state,
                            &Action::Attack {
                                attackers: vec![id],
                            },
                        )
                    })
                    .collect(),
            },
            Awaiting::Guards(_) => Action::Guard {
                guards: self.guards_that_survive(rules, state),
            },
            Awaiting::Discard(_) => {
                let (position, card) = *self.hand(state).last().unwrap();
                Action::Discard { position, card }
            }
        }
    }

    /// A wellspring first, then all mana, then the most expensive card that can be paid.
    fn first_main_action(&self, rules: &RuleSet, state: &GameState) -> Option<Action> {
        let is_my_first_main =
            state.active == self.seat && state.phase == Phase::FirstMain && state.chain.is_empty();
        if !is_my_first_main {
            return None;
        }
        let hand = self.hand(state);
        let mut expensive_first = hand.clone();
        expensive_first
            .sort_by_key(|&(_, card)| std::cmp::Reverse(rules.card(card).unwrap().cost.total()));

        let wellsprings = hand
            .iter()
            .map(|&(position, card)| Action::PlayWellspring { position, card });
        let channels = state.field.keys().map(|&source| Action::Channel { source });
        let invokes = expensive_first
            .iter()
            .map(|&(position, card)| Action::Invoke {
                position,
                card,
                target: self.target_for(rules, state, rules.card(card).unwrap()),
            });
        wellsprings
            .chain(channels)
            .chain(invokes)
            .find(|action| self.is_legal(rules, state, action))
    }

    fn target_for(&self, rules: &RuleSet, state: &GameState, card: &CardDef) -> Option<Target> {
        let helps = card
            .effects()
            .iter()
            .any(|e| matches!(e, Effect::Pump { attack: 0.., .. }));
        let side = match card.chosen_aim()? {
            Aim::Any => return Some(Target::Master(self.seat.other())),
            Aim::Spell | Aim::EnemyMaster | Aim::OwnMaster => return None,
            Aim::OwnBestia => self.seat,
            Aim::Bestia if helps => self.seat,
            Aim::Bestia | Aim::EnemyBestia => self.seat.other(),
        };
        state
            .field
            .iter()
            .find(|(_, on_field)| {
                on_field.master == side && rules.card(on_field.card).unwrap().is_bestia()
            })
            .map(|(&id, _)| Target::Bestia(id))
    }

    fn guards_that_survive(&self, rules: &RuleSet, state: &GameState) -> Vec<GuardOrder> {
        let mut free: Vec<FieldId> = state.field.keys().copied().collect();
        let mut orders = Vec::new();
        for &attacker in &state.battle.attackers {
            let (attack, _) = attack_and_health(rules, state, attacker);
            let survivor = free.iter().position(|&guard| {
                let order = GuardOrder { guard, attacker };
                attack_and_health(rules, state, guard).1 > attack
                    && self.is_legal(
                        rules,
                        state,
                        &Action::Guard {
                            guards: vec![order],
                        },
                    )
            });
            if let Some(index) = survivor {
                orders.push(GuardOrder {
                    guard: free.remove(index),
                    attacker,
                });
            }
        }
        orders
    }

    fn is_legal(&self, rules: &RuleSet, state: &GameState, action: &Action) -> bool {
        step(rules, state, self.seat, action).is_ok()
    }
}

fn attack_and_health(rules: &RuleSet, state: &GameState, id: FieldId) -> (i32, i32) {
    let on_field = &state.field[&id];
    match rules.card(on_field.card).unwrap().kind {
        CardKind::Bestia { attack, health, .. } => (
            attack + on_field.attack_bonus,
            health + on_field.health_bonus - on_field.damage,
        ),
        _ => (0, 0),
    }
}

pub fn card_from_hand(action: &Action) -> Option<(u32, CardId)> {
    match *action {
        Action::PlayWellspring { position, card }
        | Action::Invoke { position, card, .. }
        | Action::Discard { position, card } => Some((position, card)),
        _ => None,
    }
}
