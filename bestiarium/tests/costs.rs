//! Costs beyond the mana on the card: an X the master chooses, mana from cards, and upkeep.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::element::{Element, Mana};
use bestiarium::state::{Awaiting, Phase, Seat::*, Target};
use support::*;

fn blaze(table: &Table, x: u32) -> Action {
    let Action::Invoke {
        position,
        card,
        target,
        ..
    } = table.invoke_action(First, BLAZE, Some(Target::Master(Second)))
    else {
        unreachable!()
    };
    Action::Invoke {
        position,
        card,
        target,
        x,
    }
}

#[test]
fn a_mana_ability_gives_its_mana_at_once() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let idol = table.summon(First, MANA_IDOL);
    let tap = Action::Activate {
        source: idol,
        ability: 0,
        target: None,
    };
    table.act(First, tap);

    assert!(table.state.chain.is_empty());
    assert_eq!(
        table.state.master(First).mana,
        Mana::of(&[(Element::Fire, 2)])
    );
}

#[test]
fn x_is_paid_on_top_of_the_cost_and_sets_the_effect() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let idol = table.summon(First, MANA_IDOL);
    let spring = table.wellspring(First, FIRE_SPRING);
    table.act(
        First,
        Action::Activate {
            source: idol,
            ability: 0,
            target: None,
        },
    );
    table.act(First, Action::Channel { source: spring });

    assert_eq!(
        table.attempt(First, blaze(&table, 3)),
        Err(Illegal::CannotPay)
    );
    table.act(First, blaze(&table, 2));
    table.both_pass();
    assert_eq!(table.health(Second), 18);
    assert!(table.state.master(First).mana.is_empty());
}

#[test]
fn only_a_card_with_x_takes_an_x() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let Action::Invoke {
        position,
        card,
        target,
        ..
    } = table.invoke_action(First, GRUNT, None)
    else {
        unreachable!()
    };
    let with_x = Action::Invoke {
        position,
        card,
        target,
        x: 1,
    };
    assert_eq!(table.attempt(First, with_x), Err(Illegal::BadX));
}

#[test]
fn an_upkeep_is_asked_at_dawn_and_refusing_it_has_its_price() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let beast = table.summon(First, HUNGRY_BEAST);
    let spring = table.wellspring(First, FIRE_SPRING);
    table.next_turn();
    while table.state.active == Second {
        table.idle();
    }
    assert_eq!(table.state.awaiting, Awaiting::Upkeep(First));
    assert_eq!(table.attempt(First, Action::Pass), Err(Illegal::NotAwaited));
    assert_eq!(
        table.attempt(First, Action::PayUpkeep),
        Err(Illegal::CannotPay)
    );

    let refused = table.attempt(First, Action::SkipUpkeep).unwrap();
    assert_eq!(refused.master(First).health, 17);
    assert!(refused.field.contains_key(&beast));

    table.act(First, Action::Channel { source: spring });
    table.act(First, Action::PayUpkeep);
    assert_eq!(table.health(First), 20);
    assert_eq!(table.state.awaiting, Awaiting::Initiative(First));
}

#[test]
fn an_unpaid_upkeep_without_another_price_buries_the_card() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let mirage = table.summon(First, MIRAGE);
    table.next_turn();
    assert!(
        table.is_on_field(mirage),
        "the other master's Dawn asks nothing"
    );
    table.next_turn();
    assert_eq!(table.state.awaiting, Awaiting::Upkeep(First));
    table.act(First, Action::SkipUpkeep);
    assert!(!table.is_on_field(mirage));
    assert_eq!(table.state.master(First).grave, [MIRAGE]);
}
