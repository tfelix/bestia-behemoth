//! Relics and Sigils: cards that stay on the field and change the game while they are there.

mod support;

use bestiarium::action::Illegal;
use bestiarium::state::{Phase, Seat::*, Target};
use support::*;

fn numbers(table: &Table, id: bestiarium::state::FieldId) -> (i32, i32) {
    table.state.bestia_numbers(&table.rules, id).unwrap()
}

#[test]
fn a_relic_stays_on_the_field_and_boosts_only_its_masters_bestias() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let own = table.summon(First, GRUNT);
    let banner = table.summon(First, BANNER);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let enemy = table.summon(Second, GRUNT);

    assert!(table.state.field.contains_key(&banner));
    assert_eq!(numbers(&table, own), (3, 3));
    assert_eq!(numbers(&table, enemy), (2, 2));
    assert_eq!(table.state.bestia_numbers(&table.rules, banner), None);
}

#[test]
fn a_relic_does_not_fight_and_is_no_bestia_for_a_spell() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let banner = table.summon(First, BANNER);
    let bolt = table.invoke_action(First, BOLT, Some(Target::Bestia(banner)));
    assert_eq!(table.attempt(First, bolt), Err(Illegal::BadTarget));

    table.next_turn();
    table.next_turn();
    table.skip_to(Phase::Attack);
    let attack = bestiarium::action::Action::Attack {
        attackers: vec![banner],
    };
    assert_eq!(
        table.attempt(First, attack),
        Err(Illegal::BadAttacker(banner))
    );
}

#[test]
fn a_sigil_that_weakens_the_enemy_kills_what_has_no_health_left() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let hawk = table.summon(First, HAWK);
    let grunt = table.summon(First, GRUNT);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    table.summon(Second, GLOOM);

    assert!(
        !table.state.field.contains_key(&hawk),
        "a 1/1 dies of -1/-1"
    );
    assert_eq!(table.state.master(First).grave, [HAWK]);
    assert_eq!(numbers(&table, grunt), (1, 1));
}

#[test]
fn destroying_a_sigil_ends_its_effect() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let gloom = table.summon(Second, GLOOM);
    assert_eq!(numbers(&table, grunt), (1, 1));

    // The second master passes the initiative.
    table.idle();
    let on_a_bestia = table.invoke_action(First, SHATTER, Some(Target::Fixture(grunt)));
    assert_eq!(table.attempt(First, on_a_bestia), Err(Illegal::BadTarget));
    table.invoke(First, SHATTER, Some(Target::Fixture(gloom)));
    table.both_pass();

    assert!(!table.state.field.contains_key(&gloom));
    assert_eq!(table.state.master(Second).grave, [GLOOM]);
    assert_eq!(numbers(&table, grunt), (2, 2));
}

#[test]
fn a_granted_keyword_counts_like_one_on_the_card() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    table.summon(First, UPDRAFT);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let guard = table.summon(Second, GRUNT);
    table.next_turn();

    table.attack(&[grunt]);
    table.skip_to(Phase::Guard);
    let guards = vec![bestiarium::action::GuardOrder {
        guard,
        attacker: grunt,
    }];
    let on_the_ground = bestiarium::action::Action::Guard { guards };
    assert_eq!(
        table.attempt(Second, on_the_ground),
        Err(Illegal::BadGuard(guard))
    );
}

#[test]
fn a_bestia_with_granted_eager_attacks_in_the_turn_it_enters() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.summon(First, SPUR);
    let grunt = table.summon(First, GRUNT);
    table.attack(&[grunt]);
    table.clash();
    assert_eq!(table.state.master(Second).health, 18);
}
