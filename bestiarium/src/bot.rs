//! A simple opponent: it plays what it can pay for, attacks with everything and only guards when
//! the guard survives. It is a practice partner and the player of recorded test matches.

use crate::action::{Action, GuardOrder};
use crate::card::{Aim, CardDef, CardId, CardKind, Effect, chosen_aim};
use crate::kernel::step;
use crate::rules::RuleSet;
use crate::state::{Awaiting, FieldId, GameState, Phase, Seat, Target};
use crate::transcript::Bytes;

/// The action a simple opponent takes for `seat`, which holds `hand` as draw numbers and cards.
/// `card_drawn_as` gives the face of any card that left the deck of `seat`.
pub fn choose(
    rules: &RuleSet,
    state: &GameState,
    seat: Seat,
    hand: &[(u32, CardId)],
    card_drawn_as: &dyn Fn(u32) -> CardId,
) -> Action {
    match state.awaiting {
        Awaiting::Mulligan(_) => start_hand_action(rules, hand),
        Awaiting::Initiative(_) => {
            first_main_action(rules, state, seat, hand).unwrap_or(Action::Pass)
        }
        Awaiting::Attackers(_) => Action::Attack {
            attackers: state
                .field
                .keys()
                .copied()
                .filter(|&id| {
                    is_legal(
                        rules,
                        state,
                        seat,
                        &Action::Attack {
                            attackers: vec![id],
                        },
                    )
                })
                .collect(),
        },
        Awaiting::Guards(_) => Action::Guard {
            guards: guards_that_survive(rules, state, seat),
        },
        Awaiting::Upkeep(_) => upkeep_action(rules, state, seat),
        Awaiting::Mill(_) => {
            let position = state.master(seat).to_mill[0];
            Action::Mill {
                position,
                card: card_drawn_as(position),
            }
        }
        Awaiting::Arrange(_) => Action::Arrange {
            top: (0..state.master(seat).to_arrange).collect(),
            bottom: Vec::new(),
        },
        Awaiting::Discard(_) => {
            let &(position, card) = hand.last().expect("a master who must discard holds cards");
            Action::Discard { position, card }
        }
        // A bot has no hash chain. The state's hash is random enough for a match that nobody
        // has to trust; a log asks for the chain link instead.
        Awaiting::Pick(_) => Action::Pick {
            value: Bytes(state.hash()),
        },
    }
}

/// With fewer cards a new hand costs more than it helps.
const SMALLEST_HAND_TO_GIVE_UP: usize = 4;

/// A new hand if this one has no wellspring, or if the first one has nearly nothing else.
fn start_hand_action(rules: &RuleSet, hand: &[(u32, CardId)]) -> Action {
    let is_wellspring =
        |card| matches!(rules.card(card).unwrap().kind, CardKind::Wellspring { .. });
    let wellsprings = hand
        .iter()
        .filter(|&&(_, card)| is_wellspring(card))
        .count();
    let is_first_hand = hand.len() == rules.params.start_hand as usize;
    let has_no_mana = wellsprings == 0 && hand.len() > SMALLEST_HAND_TO_GIVE_UP;
    let has_only_mana = is_first_hand && wellsprings + 1 >= hand.len();
    if has_no_mana || has_only_mana {
        Action::Mulligan
    } else {
        Action::Keep
    }
}

/// A wellspring first, then all mana, then the most expensive card that can be paid, then every
/// ability that can be used.
fn first_main_action(
    rules: &RuleSet,
    state: &GameState,
    seat: Seat,
    hand: &[(u32, CardId)],
) -> Option<Action> {
    let is_my_first_main =
        state.active == seat && state.phase == Phase::FirstMain && state.chain.is_empty();
    if !is_my_first_main {
        return None;
    }
    let mut expensive_first = hand.to_vec();
    expensive_first
        .sort_by_key(|&(_, card)| std::cmp::Reverse(rules.card(card).unwrap().cost.total()));

    let wellsprings = hand
        .iter()
        .map(|&(position, card)| Action::PlayWellspring { position, card });
    let channels = state.field.keys().map(|&source| Action::Channel { source });
    let invokes = expensive_first
        .iter()
        .map(|&(position, card)| {
            let def = rules.card(card).unwrap();
            Action::Invoke {
                position,
                card,
                target: target_for(rules, state, seat, def.effects()),
                x: x_for(state, seat, def),
            }
        })
        // An X of 0 does nothing.
        .filter(|action| !matches!(action, Action::Invoke { card, x: 0, .. } if rules.card(*card).unwrap().x));
    let abilities = state.field.iter().flat_map(|(&source, on_field)| {
        let abilities = rules.card(on_field.card).unwrap().abilities();
        abilities
            .iter()
            .zip(0..)
            .map(move |(ability, number)| Action::Activate {
                source,
                ability: number,
                target: target_for(rules, state, seat, &ability.effects),
            })
    });
    wellsprings
        .chain(channels)
        .chain(invokes)
        .chain(abilities)
        .find(|action| is_legal(rules, state, seat, action))
}

/// All the mana that is left after the fixed cost.
fn x_for(state: &GameState, seat: Seat, card: &CardDef) -> u32 {
    let pool = state.master(seat).mana.total();
    if card.x {
        pool.saturating_sub(card.cost.total())
    } else {
        0
    }
}

/// Pays if it can, with all the mana it has.
fn upkeep_action(rules: &RuleSet, state: &GameState, seat: Seat) -> Action {
    let channels = state.field.keys().map(|&source| Action::Channel { source });
    let mut wanted = [Action::PayUpkeep].into_iter().chain(channels);
    wanted
        .find(|action| is_legal(rules, state, seat, action))
        .unwrap_or(Action::SkipUpkeep)
}

fn target_for(
    rules: &RuleSet,
    state: &GameState,
    seat: Seat,
    effects: &[Effect],
) -> Option<Target> {
    let helps = effects
        .iter()
        .any(|e| matches!(e, Effect::Pump { attack: 0.., .. }));
    let side = match chosen_aim(effects)? {
        Aim::Any => return Some(Target::Master(seat.other())),
        Aim::Fixture => return enemy_fixture(rules, state, seat),
        Aim::Master => return Some(Target::Master(seat.other())),
        Aim::Spell | Aim::EnemyMaster | Aim::OwnMaster | Aim::Itself => return None,
        Aim::OwnBestia => seat,
        Aim::Bestia if helps => seat,
        Aim::Bestia | Aim::EnemyBestia => seat.other(),
    };
    state
        .field
        .iter()
        .find(|(_, on_field)| {
            on_field.master == side && rules.card(on_field.card).unwrap().is_bestia()
        })
        .map(|(&id, _)| Target::Bestia(id))
}

fn enemy_fixture(rules: &RuleSet, state: &GameState, seat: Seat) -> Option<Target> {
    let is_enemy_fixture = |on_field: &crate::state::FieldCard| {
        on_field.master != seat && rules.card(on_field.card).unwrap().is_fixture()
    };
    let (&id, _) = state
        .field
        .iter()
        .find(|(_, on_field)| is_enemy_fixture(on_field))?;
    Some(Target::Fixture(id))
}

fn guards_that_survive(rules: &RuleSet, state: &GameState, seat: Seat) -> Vec<GuardOrder> {
    let mut free: Vec<FieldId> = state.field.keys().copied().collect();
    let mut orders = Vec::new();
    for &attacker in &state.battle.attackers {
        let (attack, _) = attack_and_health(rules, state, attacker);
        let survivor = free.iter().position(|&guard| {
            let order = GuardOrder { guard, attacker };
            attack_and_health(rules, state, guard).1 > attack
                && is_legal(
                    rules,
                    state,
                    seat,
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

fn is_legal(rules: &RuleSet, state: &GameState, seat: Seat, action: &Action) -> bool {
    step(rules, state, seat, action).is_ok()
}

fn attack_and_health(rules: &RuleSet, state: &GameState, id: FieldId) -> (i32, i32) {
    state.bestia_numbers(rules, id).unwrap_or((0, 0))
}
