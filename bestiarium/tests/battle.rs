mod support;

use bestiarium::action::{Action, GuardOrder, Illegal};
use bestiarium::state::{FieldId, Phase, Seat::*, Target};
use support::*;

/// First summons `attackers` in turn 1 and Second summons `guards` in turn 2.
/// The table is then in turn 3, where the attackers are no longer drowsy.
fn armies(
    attackers: &[bestiarium::card::CardId],
    guards: &[bestiarium::card::CardId],
) -> (Table, Vec<FieldId>, Vec<FieldId>) {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let attackers = attackers
        .iter()
        .map(|&card| table.summon(First, card))
        .collect();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let guards = guards
        .iter()
        .map(|&card| table.summon(Second, card))
        .collect();
    table.next_turn();
    (table, attackers, guards)
}

#[test]
fn an_unguarded_attacker_hits_the_master_and_is_exhausted() {
    let (mut table, grunt, _) = armies(&[GRUNT], &[]);
    table.attack(&grunt);
    assert!(table.state.field[&grunt[0]].exhausted);
    table.clash();
    assert_eq!(table.health(Second), 18);
}

#[test]
fn a_bestia_is_drowsy_in_the_turn_it_enters_unless_it_is_eager() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    let charger = table.summon(First, CHARGER);
    table.skip_to(Phase::Attack);
    let with_grunt = Action::Attack {
        attackers: vec![grunt],
    };
    assert_eq!(
        table.attempt(First, with_grunt).unwrap_err(),
        Illegal::BadAttacker(grunt)
    );
    table.attack(&[charger]);
    table.clash();
    assert_eq!(table.health(Second), 17);
}

#[test]
fn a_rooted_bestia_cannot_attack() {
    let (mut table, wall, _) = armies(&[WALL], &[]);
    table.skip_to(Phase::Attack);
    let attack = Action::Attack {
        attackers: wall.clone(),
    };
    assert_eq!(
        table.attempt(First, attack).unwrap_err(),
        Illegal::BadAttacker(wall[0])
    );
}

#[test]
fn attacker_and_guard_hurt_each_other_and_the_master_is_safe() {
    let (mut table, attackers, guards) = armies(&[GRUNT], &[GRUNT]);
    table.attack(&attackers);
    table.guard(&[(guards[0], attackers[0])]);
    table.clash();
    assert!(!table.is_on_field(attackers[0]) && !table.is_on_field(guards[0]));
    assert_eq!(table.health(Second), 20);
}

#[test]
fn only_soaring_or_skyguard_guards_against_soaring() {
    let (mut table, hawk, guards) = armies(&[HAWK], &[GRUNT, ARCHER]);
    let (grunt, archer) = (guards[0], guards[1]);
    table.attack(&hawk);
    table.skip_to(Phase::Guard);
    let by_grunt = Action::Guard {
        guards: vec![GuardOrder {
            guard: grunt,
            attacker: hawk[0],
        }],
    };
    assert_eq!(
        table.attempt(Second, by_grunt).unwrap_err(),
        Illegal::BadGuard(grunt)
    );
    table.guard(&[(archer, hawk[0])]);
    table.clash();
    assert!(!table.is_on_field(hawk[0]));
    assert!(table.is_on_field(archer));
}

#[test]
fn pounce_kills_before_the_guard_strikes_back() {
    let (mut table, lancer, grunt) = armies(&[LANCER], &[GRUNT]);
    table.attack(&lancer);
    table.guard(&[(grunt[0], lancer[0])]);
    table.clash();
    assert!(table.is_on_field(lancer[0]));
    assert!(!table.is_on_field(grunt[0]));
}

#[test]
fn overrun_carries_the_damage_beyond_the_guards_to_the_master() {
    let (mut table, mammoth, grunts) = armies(&[MAMMOTH], &[GRUNT, GRUNT]);
    table.attack(&mammoth);
    table.guard(&[(grunts[0], mammoth[0]), (grunts[1], mammoth[0])]);
    table.clash();
    assert!(!table.is_on_field(grunts[0]) && !table.is_on_field(grunts[1]));
    assert_eq!(table.health(Second), 19);
    assert_eq!(table.state.field[&mammoth[0]].damage, 4);
}

#[test]
fn without_overrun_the_extra_damage_is_wasted() {
    let (mut table, charger, hawk) = armies(&[CHARGER], &[HAWK]);
    table.attack(&charger);
    table.guard(&[(hawk[0], charger[0])]);
    table.clash();
    assert_eq!(table.health(Second), 20);
}

#[test]
fn a_watchful_attacker_stays_ready() {
    let (mut table, sentinel, _) = armies(&[SENTINEL], &[]);
    table.attack(&sentinel);
    assert!(!table.state.field[&sentinel[0]].exhausted);
}

#[test]
fn an_exhausted_bestia_cannot_guard() {
    let (mut table, attackers, guards) = armies(&[GRUNT], &[GRUNT]);
    table.attack(&attackers);
    table.invoke(First, DAZE, Some(Target::Bestia(guards[0])));
    table.both_pass();
    table.skip_to(Phase::Guard);
    let guard = Action::Guard {
        guards: vec![GuardOrder {
            guard: guards[0],
            attacker: attackers[0],
        }],
    };
    assert_eq!(
        table.attempt(Second, guard).unwrap_err(),
        Illegal::BadGuard(guards[0])
    );
}

#[test]
fn a_guarded_attacker_whose_guard_is_gone_deals_no_damage() {
    let (mut table, attackers, guards) = armies(&[GRUNT], &[GRUNT]);
    table.attack(&attackers);
    table.guard(&[(guards[0], attackers[0])]);
    table.invoke(First, BOLT, Some(Target::Bestia(guards[0])));
    table.both_pass();
    table.clash();
    assert!(table.is_on_field(attackers[0]));
    assert_eq!(table.health(Second), 20);
}

#[test]
fn a_pump_in_the_guard_phase_decides_the_clash() {
    let (mut table, attackers, guards) = armies(&[GRUNT], &[GRUNT]);
    table.attack(&attackers);
    table.guard(&[(guards[0], attackers[0])]);
    table.act(First, Action::Pass);
    table.invoke(Second, GROWTH, Some(Target::Bestia(guards[0])));
    table.both_pass();
    table.clash();
    assert!(!table.is_on_field(attackers[0]));
    assert!(table.is_on_field(guards[0]));
}

#[test]
fn damage_and_pumps_end_with_the_turn() {
    let (mut table, mammoth, grunt) = armies(&[MAMMOTH], &[GRUNT]);
    table.attack(&mammoth);
    table.guard(&[(grunt[0], mammoth[0])]);
    table.clash();
    table.invoke(First, GROWTH, Some(Target::Bestia(mammoth[0])));
    table.both_pass();
    assert_eq!(table.state.field[&mammoth[0]].damage, 2);
    table.next_turn();
    let mammoth = &table.state.field[&mammoth[0]];
    assert_eq!(
        (mammoth.damage, mammoth.attack_bonus, mammoth.health_bonus),
        (0, 0, 0)
    );
}
