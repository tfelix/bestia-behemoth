//! What the human master may do right now, found by trying each candidate on the kernel.

use bestiarium::action::{Action, GuardOrder};
use bestiarium::card::CardId;
use bestiarium::kernel::step;
use bestiarium::rules::RuleSet;
use bestiarium::state::{Awaiting, FieldId, GameState, Seat, Target};
use bestiarium::text::{ability_text, cost_text};
use serde::Serialize;
use std::collections::BTreeMap;

#[derive(Serialize)]
pub struct Options {
    pub wellsprings: Vec<u32>,
    pub channels: Vec<FieldId>,
    pub invokes: Vec<InvokeOption>,
    pub activations: Vec<ActivateOption>,
    pub attackers: Vec<FieldId>,
    pub guards: Vec<GuardOrder>,
    /// Attackers that need more than one guard, with the number.
    pub guards_needed: BTreeMap<FieldId, usize>,
    /// Pairs that may attack as a pack: the one in front, the one behind.
    pub packs: Vec<(FieldId, FieldId)>,
    /// The card that asks for its upkeep now.
    pub upkeep: Option<UpkeepOption>,
    /// The master may still take a new start hand.
    pub mulligan: bool,
    /// Nothing but a pass is possible, so the page may pass for the master.
    pub only_pass: bool,
}

#[derive(Serialize)]
pub struct InvokeOption {
    pub position: u32,
    pub card: CardId,
    /// `None` stands for an invoke without a target.
    pub targets: Vec<Option<Target>>,
    /// For a card with X in its cost: the largest X the master can pay.
    pub max_x: u32,
}

#[derive(Serialize)]
pub struct UpkeepOption {
    pub source: FieldId,
    pub card: CardId,
    pub cost: String,
    pub can_pay: bool,
}

#[derive(Serialize)]
pub struct ActivateOption {
    pub source: FieldId,
    pub ability: u32,
    pub card: CardId,
    pub text: String,
    pub targets: Vec<Option<Target>>,
}

pub fn options(rules: &RuleSet, state: &GameState, seat: Seat, hand: &[(u32, CardId)]) -> Options {
    let legal = |state: &GameState, action: Action| step(rules, state, seat, &action).is_ok();
    let own: Vec<FieldId> = state
        .field
        .iter()
        .filter(|(_, card)| card.master == seat)
        .map(|(&id, _)| id)
        .collect();

    let channels: Vec<FieldId> = own
        .iter()
        .copied()
        .filter(|&source| legal(state, Action::Channel { source }))
        .collect();
    // The page pays for a card by channeling first, so a card counts as playable with all mana.
    let with_all_mana = channels.iter().fold(state.clone(), |state, &source| {
        step(rules, &state, seat, &Action::Channel { source }).unwrap_or(state)
    });
    let candidates = target_candidates(state);
    let invokes: Vec<InvokeOption> = hand
        .iter()
        .map(|&(position, card)| InvokeOption {
            position,
            card,
            max_x: max_x(rules, &with_all_mana, card),
            targets: candidates
                .iter()
                .copied()
                .filter(|&target| {
                    legal(
                        &with_all_mana,
                        Action::Invoke {
                            position,
                            card,
                            target,
                            x: 0,
                        },
                    )
                })
                .collect(),
        })
        .filter(|option| !option.targets.is_empty())
        .collect();
    let activations: Vec<ActivateOption> = own
        .iter()
        .flat_map(|&source| {
            let card = state.field[&source].card;
            let abilities = rules.card(card).map_or(&[][..], |card| card.abilities());
            abilities
                .iter()
                .zip(0..)
                .map(move |(ability, number)| (source, card, number, ability))
        })
        .map(|(source, card, ability, definition)| ActivateOption {
            source,
            ability,
            card,
            text: ability_text(definition),
            targets: candidates
                .iter()
                .copied()
                .filter(|&target| {
                    legal(
                        &with_all_mana,
                        Action::Activate {
                            source,
                            ability,
                            target,
                        },
                    )
                })
                .collect(),
        })
        .filter(|option| !option.targets.is_empty())
        .collect();
    let wellsprings: Vec<u32> = hand
        .iter()
        .filter(|&&(position, card)| legal(state, Action::PlayWellspring { position, card }))
        .map(|&(position, _)| position)
        .collect();

    let attackers = own
        .iter()
        .copied()
        .filter(|&id| {
            legal(
                state,
                Action::Attack {
                    attackers: vec![id],
                },
            )
        })
        .collect();
    let guards = own
        .iter()
        .flat_map(|&guard| {
            state
                .battle
                .attackers
                .iter()
                .map(move |&attacker| GuardOrder { guard, attacker })
        })
        .filter(|&order| {
            state.awaiting == Awaiting::Guards(seat) && state.can_guard(rules, seat, order)
        })
        .collect();
    let guards_needed = state.battle.attackers.iter();
    let guards_needed = guards_needed
        .map(|&attacker| (attacker, state.guards_needed(rules, attacker)))
        .filter(|&(_, needed)| needed > 1)
        .collect();
    let pairs = own
        .iter()
        .flat_map(|&front| own.iter().map(move |&behind| (front, behind)));
    let packs = pairs
        .filter(|&(front, behind)| legal(state, Action::FormPack { front, behind }))
        .collect();
    let upkeep = state.upkeep_due.first().and_then(|&source| {
        let card = rules.card(state.field.get(&source)?.card)?;
        Some(UpkeepOption {
            source,
            card: card.id,
            cost: cost_text(&card.upkeep.as_ref()?.cost),
            can_pay: legal(&with_all_mana, Action::PayUpkeep),
        })
    });

    let only_pass = state.awaiting == Awaiting::Initiative(seat)
        && invokes.is_empty()
        && activations.is_empty()
        && wellsprings.is_empty();
    Options {
        wellsprings,
        channels,
        invokes,
        activations,
        attackers,
        guards,
        guards_needed,
        packs,
        upkeep,
        mulligan: legal(state, Action::Mulligan),
        only_pass,
    }
}

/// The mana left after the fixed cost of a card with X, 0 for any other card.
fn max_x(rules: &RuleSet, with_all_mana: &GameState, card: CardId) -> u32 {
    let Some(card) = rules.card(card).filter(|card| card.x) else {
        return 0;
    };
    let pool = with_all_mana
        .master(with_all_mana.awaiting.seat())
        .mana
        .total();
    pool.saturating_sub(card.cost.total())
}

fn target_candidates(state: &GameState) -> Vec<Option<Target>> {
    let masters = [Seat::First, Seat::Second].map(Target::Master);
    let field = state
        .field
        .keys()
        .flat_map(|&id| [Target::Bestia(id), Target::Fixture(id)]);
    let spells = state.chain.iter().map(|spell| Target::Spell(spell.id));
    std::iter::once(None)
        .chain(masters.into_iter().chain(field).chain(spells).map(Some))
        .collect()
}
