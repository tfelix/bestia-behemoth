//! The keywords beyond the plain battle ones: who dies, who heals, who can be aimed at.

mod support;

use bestiarium::action::{Action, GuardOrder, Illegal};
use bestiarium::state::{Phase, Seat::*, Target};
use support::*;

#[test]
fn venom_kills_whatever_it_damages() {
    let (mut table, viper, mammoth) = Table::with_armies(&[VIPER], &[MAMMOTH]);
    table.attack(&viper);
    table.guard(&[(mammoth[0], viper[0])]);
    table.clash();
    assert!(!table.is_on_field(mammoth[0]));
    assert!(!table.is_on_field(viper[0]));
}

#[test]
fn leech_heals_its_master_by_the_damage_dealt() {
    let (mut table, leecher, _) = Table::with_armies(&[LEECHER], &[]);
    table.attack(&leecher);
    table.clash();
    assert_eq!(table.health(Second), 18);
    assert_eq!(table.health(First), 22);
}

#[test]
fn a_bestia_with_ambush_is_invoked_like_a_quick() {
    let mut table = Table::new();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    table.idle();
    let grunt = table.invoke_action(First, GRUNT, None);
    assert_eq!(table.attempt(First, grunt), Err(Illegal::WrongTime));
    table.invoke(First, LURKER, None);
    table.both_pass();
    assert_eq!(table.state.field.len(), 1);
}

#[test]
fn warded_stops_enemy_spells_and_veiled_stops_all() {
    let (mut table, own, enemy) = Table::with_armies(&[CHARMED_ELK, WRAITH], &[]);
    let _ = enemy;
    table.skip_to(Phase::FirstMain);
    let (elk, wraith) = (Target::Bestia(own[0]), Target::Bestia(own[1]));

    let on_own_wraith = table.invoke_action(First, GROWTH, Some(wraith));
    assert_eq!(table.attempt(First, on_own_wraith), Err(Illegal::BadTarget));
    assert!(
        table
            .attempt(First, table.invoke_action(First, GROWTH, Some(elk)))
            .is_ok()
    );

    table.idle();
    let on_enemy_elk = table.invoke_action(Second, BOLT, Some(elk));
    assert_eq!(table.attempt(Second, on_enemy_elk), Err(Illegal::BadTarget));
}

#[test]
fn unbreakable_survives_damage_and_destroy_but_not_lost_health() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let golem = table.summon(First, GOLEM);
    table.invoke(First, BOLT, Some(Target::Bestia(golem)));
    table.both_pass();
    table.invoke(First, DOOM, Some(Target::Bestia(golem)));
    table.both_pass();
    assert!(table.is_on_field(golem));

    table.next_turn();
    table.skip_to(Phase::FirstMain);
    table.summon(Second, GLOOM);
    table.summon(Second, GLOOM);
    assert!(!table.is_on_field(golem), "a 2/2 with -2/-2 has no health");
}

#[test]
fn daunting_needs_its_number_of_guards() {
    let (mut table, brute, grunts) = Table::with_armies(&[BRUTE], &[GRUNT, GRUNT]);
    table.attack(&brute);
    table.skip_to(Phase::Guard);
    let order = |guard| GuardOrder {
        guard,
        attacker: brute[0],
    };
    let alone = Action::Guard {
        guards: vec![order(grunts[0])],
    };
    assert_eq!(
        table.attempt(Second, alone),
        Err(Illegal::BadGuard(grunts[0]))
    );
    let together = Action::Guard {
        guards: vec![order(grunts[0]), order(grunts[1])],
    };
    assert!(table.attempt(Second, together).is_ok());
}

#[test]
fn stride_cannot_be_guarded_by_a_master_with_that_wellspring() {
    let (mut table, strider, grunt) = Table::with_armies(&[MARSH_STRIDER], &[GRUNT]);
    let guard = Action::Guard {
        guards: vec![GuardOrder {
            guard: grunt[0],
            attacker: strider[0],
        }],
    };
    table.attack(&strider);
    table.skip_to(Phase::Guard);
    assert!(
        table.attempt(Second, guard.clone()).is_ok(),
        "no water wellspring yet"
    );

    let (mut table, strider, grunt) = Table::with_armies(&[MARSH_STRIDER], &[GRUNT]);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    table.wellspring(Second, WATER_SPRING);
    table.next_turn();
    table.attack(&strider);
    table.skip_to(Phase::Guard);
    let guard = Action::Guard {
        guards: vec![GuardOrder {
            guard: grunt[0],
            attacker: strider[0],
        }],
    };
    assert_eq!(
        table.attempt(Second, guard),
        Err(Illegal::BadGuard(grunt[0]))
    );
}

#[test]
fn immune_keeps_off_spells_damage_and_guards_of_that_element() {
    let (mut table, walker, _) = Table::with_armies(&[ASH_WALKER], &[]);
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let spring = table.wellspring(Second, FIRE_SPRING);
    table.act(Second, Action::Channel { source: spring });
    let flare = table.invoke_action(Second, FLARE, Some(Target::Bestia(walker[0])));
    assert_eq!(table.attempt(Second, flare), Err(Illegal::BadTarget));
    let bolt = table.invoke_action(Second, BOLT, Some(Target::Bestia(walker[0])));
    assert!(
        table.attempt(Second, bolt).is_ok(),
        "a card of no element still hits"
    );

    table.invoke(Second, EMBER, None);
    table.both_pass();
    let ember = *table.state.field.keys().next_back().unwrap();
    table.next_turn();
    table.attack(&walker);
    table.skip_to(Phase::Guard);
    let guard = Action::Guard {
        guards: vec![GuardOrder {
            guard: ember,
            attacker: walker[0],
        }],
    };
    assert_eq!(table.attempt(Second, guard), Err(Illegal::BadGuard(ember)));
}

#[test]
fn an_immune_guard_takes_no_battle_damage_from_that_element() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.pay_and_invoke(First, FIRE_SPRING, EMBER, None);
    table.both_pass();
    let ember = *table.state.field.keys().next_back().unwrap();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let walker = table.summon(Second, ASH_WALKER);
    table.next_turn();
    table.attack(&[ember]);
    table.guard(&[(walker, ember)]);
    table.clash();
    assert!(table.is_on_field(walker));
    assert!(!table.is_on_field(ember));
}
