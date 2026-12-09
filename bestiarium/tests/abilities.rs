//! Abilities: what a card on the field does when its master pays for it.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::state::{FieldId, Phase, Seat::*, Target};
use support::*;

fn use_ability(source: FieldId, target: Option<Target>) -> Action {
    Action::Activate {
        source,
        ability: 0,
        target,
    }
}

/// The first master has a Pinger that is no longer drowsy, in the First Main phase.
fn table_with_a_ready_pinger() -> (Table, FieldId) {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let pinger = table.summon(First, PINGER);
    table.next_turn();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    (table, pinger)
}

#[test]
fn an_ability_waits_on_the_chain_and_exhausts_its_card() {
    let (mut table, pinger) = table_with_a_ready_pinger();
    let at_the_enemy = use_ability(pinger, Some(Target::Master(Second)));
    table.act(First, at_the_enemy.clone());

    assert_eq!(table.state.chain.len(), 1);
    assert_eq!(table.state.master(Second).health, 20);
    assert!(table.state.field[&pinger].exhausted);
    let again = table.attempt(First, at_the_enemy.clone());
    assert_eq!(again, Err(Illegal::BadSource));

    table.both_pass();
    assert_eq!(table.state.master(Second).health, 19);
    assert!(table.state.field.contains_key(&pinger));

    table.next_turn();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    assert!(table.attempt(First, at_the_enemy).is_ok());
}

#[test]
fn a_drowsy_bestia_cannot_use_an_ability_that_exhausts_it() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let pinger = table.summon(First, PINGER);
    let at_the_enemy = use_ability(pinger, Some(Target::Master(Second)));
    assert_eq!(table.attempt(First, at_the_enemy), Err(Illegal::BadSource));
}

#[test]
fn an_ability_needs_its_own_card_its_number_and_its_target() {
    let (mut table, pinger) = table_with_a_ready_pinger();
    let target = Some(Target::Master(Second));

    let without_target = table.attempt(First, use_ability(pinger, None));
    assert_eq!(without_target, Err(Illegal::BadTarget));
    let unknown_number = Action::Activate {
        source: pinger,
        ability: 1,
        target,
    };
    assert_eq!(
        table.attempt(First, unknown_number),
        Err(Illegal::BadSource)
    );

    table.idle();
    let of_the_enemy = table.attempt(Second, use_ability(pinger, target));
    assert_eq!(of_the_enemy, Err(Illegal::BadSource));
}

#[test]
fn an_ability_is_used_like_a_quick_also_in_the_other_masters_turn() {
    let (mut table, pinger) = table_with_a_ready_pinger();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    table.idle();
    table.act(First, use_ability(pinger, Some(Target::Master(Second))));
    table.both_pass();
    assert_eq!(table.state.master(Second).health, 19);
}

#[test]
fn an_ability_cannot_be_dispelled_and_happens_even_if_its_card_dies_first() {
    let (mut table, pinger) = table_with_a_ready_pinger();
    table.act(First, use_ability(pinger, Some(Target::Master(Second))));
    let ability_on_chain = Target::Spell(table.state.chain[0].id);
    // The first master passes the initiative.
    table.idle();

    let hush = table.invoke_action(Second, HUSH, Some(ability_on_chain));
    assert_eq!(table.attempt(Second, hush), Err(Illegal::BadTarget));

    table.invoke(Second, BOLT, Some(Target::Bestia(pinger)));
    table.both_pass();
    assert!(!table.state.field.contains_key(&pinger));
    table.both_pass();
    assert_eq!(table.state.master(Second).health, 19);
}

#[test]
fn an_ability_with_a_mana_cost_can_be_used_as_often_as_it_is_paid() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    let forge = table.summon(First, FORGE);
    let sharpen = use_ability(forge, Some(Target::Bestia(grunt)));
    assert_eq!(
        table.attempt(First, sharpen.clone()),
        Err(Illegal::CannotPay)
    );

    let first_spring = table.wellspring(First, FIRE_SPRING);
    table.next_turn();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let second_spring = table.wellspring(First, FIRE_SPRING);
    for spring in [first_spring, second_spring] {
        table.act(First, Action::Channel { source: spring });
        table.act(First, sharpen.clone());
        table.both_pass();
    }
    let numbers = table.state.bestia_numbers(&table.rules, grunt);
    assert_eq!(numbers, Some((4, 2)));
    assert!(!table.state.field[&forge].exhausted);
}

#[test]
fn a_sigil_is_never_drowsy_and_its_ability_works_in_the_turn_it_enters() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let font = table.summon(First, FONT);
    let hand_before = table.state.master(First).hand_size;
    table.act(First, use_ability(font, None));
    table.both_pass();
    assert_eq!(table.state.master(First).hand_size, hand_before + 1);
}
