//! What the human master may do right now, found by trying each candidate on the kernel.

use bestiarium::action::{Action, GuardOrder};
use bestiarium::card::CardId;
use bestiarium::kernel::step;
use bestiarium::rules::RuleSet;
use bestiarium::state::{Awaiting, FieldId, GameState, Seat, Target};
use bestiarium::text::ability_text;
use serde::Serialize;

#[derive(Serialize)]
pub struct Options {
    pub wellsprings: Vec<u32>,
    pub channels: Vec<FieldId>,
    pub invokes: Vec<InvokeOption>,
    pub activations: Vec<ActivateOption>,
    pub attackers: Vec<FieldId>,
    pub guards: Vec<GuardOrder>,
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
            legal(
                state,
                Action::Guard {
                    guards: vec![order],
                },
            )
        })
        .collect();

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
        mulligan: legal(state, Action::Mulligan),
        only_pass,
    }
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
