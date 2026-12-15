//! The ways a card leaves the field, and what saves it: Regrow, Bury, Banish and sacrifice.

mod support;

use bestiarium::state::{Phase, Seat::*, Target};
use support::*;

#[test]
fn regrow_saves_a_bestia_once_and_takes_it_out_of_the_battle() {
    let (mut table, troll, mammoth) = Table::with_armies(&[TROLL], &[MAMMOTH]);
    table.skip_to(Phase::FirstMain);
    table.use_ability(troll[0], None);
    table.attack(&troll);
    table.guard(&[(mammoth[0], troll[0])]);
    table.clash();

    let saved = &table.state.field[&troll[0]];
    assert_eq!((saved.damage, saved.exhausted, saved.regrows), (0, true, 0));

    table.invoke(First, BOLT, Some(Target::Bestia(troll[0])));
    table.both_pass();
    assert!(!table.is_on_field(troll[0]), "one Regrow saves once");
}

#[test]
fn regrow_saves_from_destroy_but_not_from_bury_or_banish() {
    for (removal, survives) in [(DOOM, true), (TERROR, false), (EXILE, false)] {
        let mut table = Table::new();
        table.skip_to(Phase::FirstMain);
        let troll = table.summon(First, TROLL);
        table.use_ability(troll, None);
        table.invoke(First, removal, Some(Target::Bestia(troll)));
        table.both_pass();
        assert_eq!(table.is_on_field(troll), survives);
    }
}

#[test]
fn regrow_ends_with_the_turn() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let troll = table.summon(First, TROLL);
    table.use_ability(troll, None);
    table.next_turn();
    assert_eq!(table.state.field[&troll].regrows, 0);
}

#[test]
fn a_banished_card_leaves_the_match_without_its_died_effect() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let martyr = table.summon(First, MARTYR);
    table.invoke(First, EXILE, Some(Target::Bestia(martyr)));
    table.both_pass();

    assert_eq!(table.state.master(First).banished, [MARTYR]);
    assert_eq!(table.state.master(First).grave, [EXILE]);
    assert_eq!(table.health(Second), 20);
}

#[test]
fn bury_and_banish_take_an_unbreakable_bestia() {
    for removal in [TERROR, EXILE] {
        let mut table = Table::new();
        table.skip_to(Phase::FirstMain);
        let golem = table.summon(First, GOLEM);
        table.invoke(First, removal, Some(Target::Bestia(golem)));
        table.both_pass();
        assert!(!table.is_on_field(golem));
    }
}

#[test]
fn an_ability_can_cost_the_card_itself() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let bomb = table.summon(First, BOMB);
    table.use_ability(bomb, Some(Target::Master(Second)));

    assert!(!table.is_on_field(bomb));
    assert_eq!(table.state.master(First).grave, [BOMB]);
    assert_eq!(table.health(Second), 18);
}

#[test]
fn an_ability_can_change_its_own_card() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let breather = table.summon(First, FIREBREATHER);
    table.use_ability(breather, None);
    table.use_ability(breather, None);
    let numbers = table.state.bestia_numbers(&table.rules, breather);
    assert_eq!(numbers, Some((3, 1)));
}
