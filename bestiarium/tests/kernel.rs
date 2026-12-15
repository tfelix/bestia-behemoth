mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::element::{Element, Mana};
use bestiarium::state::{Awaiting, Outcome, Phase, Seat::*, Target};
use std::collections::BTreeSet;
use support::*;

#[test]
fn a_turn_runs_through_its_phases_and_hands_over() {
    let mut table = Table::new();
    let mut seen = vec![table.state.phase];
    while table.state.turn == 1 {
        table.idle();
        if seen.last() != Some(&table.state.phase) {
            seen.push(table.state.phase);
        }
    }
    // Nobody attacked, so the Guard phase is skipped.
    use Phase::*;
    assert_eq!(seen, [Dawn, FirstMain, Attack, SecondMain, Dusk, Dawn]);
    assert_eq!(table.state.active, Second);
    assert_eq!(table.state.awaiting, Awaiting::Initiative(Second));
}

#[test]
fn the_first_master_does_not_draw_in_the_first_turn() {
    let mut table = Table::new();
    assert_eq!(table.state.master(First).hand_size, 7);
    table.next_turn();
    assert_eq!(table.state.master(Second).hand_size, 8);
    assert_eq!(table.state.master(Second).deck_size, 32);
}

#[test]
fn only_the_awaited_master_may_act() {
    let table = Table::new();
    assert_eq!(
        table.attempt(Second, Action::Pass).unwrap_err(),
        Illegal::NotYourMove
    );
}

#[test]
fn one_wellspring_per_turn() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.wellspring(First, FIRE_SPRING);
    let second_spring = Action::PlayWellspring {
        position: 1,
        card: FIRE_SPRING,
    };
    assert_eq!(
        table.attempt(First, second_spring).unwrap_err(),
        Illegal::WrongTime
    );
}

#[test]
fn a_wellspring_gives_mana_once_per_turn_and_mana_is_lost_with_the_phase() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let spring = table.wellspring(First, FIRE_SPRING);
    table.act(First, Action::Channel { source: spring });
    assert_eq!(
        table.state.master(First).mana,
        Mana::of(&[(Element::Fire, 1)])
    );
    assert_eq!(
        table
            .attempt(First, Action::Channel { source: spring })
            .unwrap_err(),
        Illegal::BadSource
    );

    table.skip_to(Phase::SecondMain);
    assert!(table.state.master(First).mana.is_empty());
}

#[test]
fn a_card_must_be_paid_for() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let fire = table.wellspring(First, FIRE_SPRING);
    table.act(First, Action::Channel { source: fire });
    let costly = table.invoke_action(First, COSTLY, None);
    assert_eq!(
        table.attempt(First, costly).unwrap_err(),
        Illegal::CannotPay
    );

    table.next_turn();
    table.next_turn();
    table.skip_to(Phase::FirstMain);
    let water = table.wellspring(First, WATER_SPRING);
    table.act(First, Action::Channel { source: fire });
    table.act(First, Action::Channel { source: water });
    table.summon(First, COSTLY);
    assert!(table.state.master(First).mana.is_empty());
}

#[test]
fn a_hand_position_is_played_only_once_and_must_be_drawn() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.act(
        First,
        Action::Invoke {
            position: 3,
            card: GRUNT,
            target: None,
            x: 0,
        },
    );
    table.both_pass();
    let again = Action::Invoke {
        position: 3,
        card: GRUNT,
        target: None,
        x: 0,
    };
    assert_eq!(table.attempt(First, again).unwrap_err(), Illegal::NotInHand);
    let not_drawn = Action::Invoke {
        position: 7,
        card: GRUNT,
        target: None,
        x: 0,
    };
    assert_eq!(
        table.attempt(First, not_drawn).unwrap_err(),
        Illegal::NotInHand
    );
    assert_eq!(table.state.master(First).hand_size, 6);
}

#[test]
fn a_bestia_is_invoked_only_in_the_own_main_phase_on_an_empty_chain() {
    let mut table = Table::new();
    let grunt = table.invoke_action(First, GRUNT, None);
    assert_eq!(
        table.attempt(First, grunt.clone()).unwrap_err(),
        Illegal::WrongTime
    );

    table.skip_to(Phase::FirstMain);
    table.invoke(First, BOLT, Some(Target::Master(Second)));
    let grunt = table.invoke_action(First, GRUNT, None);
    assert_eq!(table.attempt(First, grunt).unwrap_err(), Illegal::WrongTime);
}

#[test]
fn a_quick_is_invoked_in_the_other_masters_turn() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.act(First, Action::Pass);
    table.invoke(Second, BOLT, Some(Target::Master(First)));
    table.both_pass();
    assert_eq!(table.health(First), 17);
    assert_eq!(table.state.phase, Phase::FirstMain);
}

#[test]
fn the_last_spell_on_the_chain_happens_first() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    table.invoke(First, BOLT, Some(Target::Bestia(grunt)));
    table.invoke(First, GROWTH, Some(Target::Bestia(grunt)));
    table.both_pass();
    table.both_pass();
    assert!(table.is_on_field(grunt), "Growth came before the Bolt");
    assert!(table.state.chain.is_empty());
}

#[test]
fn a_dispelled_spell_goes_to_the_grave_and_does_nothing() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, BOLT, Some(Target::Master(Second)));
    let bolt = table.state.chain[0].id;
    table.act(First, Action::Pass);
    table.invoke(Second, HUSH, Some(Target::Spell(bolt)));
    table.both_pass();
    assert!(table.state.chain.is_empty());
    assert_eq!(table.health(Second), 20);
    assert_eq!(table.state.master(First).grave, [BOLT]);
}

#[test]
fn a_spell_whose_target_is_gone_does_nothing() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let grunt = table.summon(First, GRUNT);
    table.invoke(First, GROWTH, Some(Target::Bestia(grunt)));
    table.invoke(First, BOLT, Some(Target::Bestia(grunt)));
    table.both_pass();
    assert!(!table.is_on_field(grunt));
    table.both_pass();
    assert_eq!(table.state.master(First).grave, [BOLT, GRUNT, GROWTH]);
}

#[test]
fn a_quick_needs_a_legal_target() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let spring = table.wellspring(First, FIRE_SPRING);
    for target in [
        None,
        Some(Target::Bestia(spring)),
        Some(Target::Master(First)),
    ] {
        let growth = table.invoke_action(First, GROWTH, target);
        assert_eq!(
            table.attempt(First, growth).unwrap_err(),
            Illegal::BadTarget
        );
    }
}

#[test]
fn a_played_effect_happens_when_the_bestia_enters() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, SPARKER, Some(Target::Master(Second)));
    table.both_pass();
    assert_eq!(table.health(Second), 19);

    table.summon(First, SPARKER);
    assert_eq!(table.state.field.len(), 2);
    assert_eq!(table.health(Second), 19);
}

#[test]
fn a_died_effect_happens_when_the_bestia_is_buried() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    let martyr = table.summon(First, MARTYR);
    table.invoke(First, DOOM, Some(Target::Bestia(martyr)));
    table.both_pass();
    assert_eq!(table.health(Second), 18);
}

#[test]
fn rituals_draw_and_heal() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, INSIGHT, None);
    table.both_pass();
    assert_eq!(table.state.master(First).hand_size, 8);
    table.invoke(First, BALM, None);
    table.both_pass();
    assert_eq!(table.health(First), 23);
}

#[test]
fn a_reshuffle_moves_the_grave_into_the_deck_and_starts_a_new_deck_order() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    table.invoke(First, BALM, None);
    table.both_pass();
    table.invoke(First, RENEWAL, None);
    table.both_pass();

    let master = table.state.master(First);
    // Balm and Renewal itself went back, then one card was drawn from the new order.
    assert!(master.grave.is_empty());
    assert_eq!(master.reshuffles.len(), 1);
    assert_eq!(master.reshuffles[0].returned, [BALM, RENEWAL]);
    assert_eq!(master.deck_size, 33 + 2 - 1);

    let before = master.deck_place(6).unwrap();
    let after = master.deck_place(7).unwrap();
    assert_eq!((before.shuffle, before.position), (0, 6));
    assert_eq!(
        after.shuffle, 1,
        "the card comes from a random place of the new order"
    );
}

#[test]
fn a_master_with_more_than_seven_cards_discards_at_dusk() {
    let mut table = Table::new();
    table.next_turn();
    table.skip_to(Phase::Dusk);
    table.both_pass();
    assert_eq!(table.state.awaiting, Awaiting::Discard(Second));
    table.idle();
    assert_eq!(table.state.master(Second).hand_size, 7);
    assert_eq!(table.state.turn, 3);
}

#[test]
fn drawing_from_an_empty_deck_loses() {
    let mut table = Table::with_decks([7, 40]);
    table.next_turn();
    table.next_turn();
    assert_eq!(table.state.outcome, Some(Outcome::Won(Second)));
    assert_eq!(
        table.attempt(First, Action::Pass).unwrap_err(),
        Illegal::GameOver
    );
}

#[test]
fn a_master_at_zero_health_loses() {
    let mut table = Table::new();
    table.skip_to(Phase::FirstMain);
    for _ in 0..7 {
        table.invoke(First, BOLT, Some(Target::Master(Second)));
        table.both_pass();
    }
    assert_eq!(table.state.outcome, Some(Outcome::Won(First)));
}

#[test]
fn conceding_works_out_of_turn() {
    let mut table = Table::new();
    table.act(Second, Action::Concede);
    assert_eq!(table.state.outcome, Some(Outcome::Won(First)));
}

#[test]
fn equal_states_have_equal_hashes() {
    let (mut one, mut other) = (Table::new(), Table::new());
    assert_eq!(one.state.hash(), other.state.hash());
    one.skip_to(Phase::FirstMain);
    assert_ne!(one.state.hash(), other.state.hash());
    other.skip_to(Phase::FirstMain);
    assert_eq!(one.state.hash(), other.state.hash());
}

#[test]
fn the_starting_master_decides_about_the_start_hand_first() {
    let mut table = Table::before_the_start_hands([40, 40]);
    assert_eq!(table.state.awaiting, Awaiting::Mulligan(First));
    assert_eq!(table.attempt(First, Action::Pass), Err(Illegal::NotAwaited));
    assert_eq!(
        table.attempt(Second, Action::Keep),
        Err(Illegal::NotYourMove)
    );

    table.act(First, Action::Keep);
    assert_eq!(table.state.awaiting, Awaiting::Mulligan(Second));
    table.act(Second, Action::Keep);
    assert_eq!(table.state.awaiting, Awaiting::Initiative(First));
    assert_eq!(
        table.attempt(First, Action::Mulligan),
        Err(Illegal::NotAwaited)
    );
}

#[test]
fn a_mulligan_shuffles_the_hand_back_and_draws_one_card_fewer() {
    let mut table = Table::before_the_start_hands([40, 40]);
    table.act(First, Action::Mulligan);

    let master = table.state.master(First);
    assert_eq!((master.hand_size, master.deck_size), (6, 34));
    assert_eq!(master.reshuffles.len(), 1);
    assert!(master.reshuffles[0].whole_deck);
    assert_eq!(master.missing_after_reshuffle(1), 0);
    // The new hand comes from random places of the new deck order.
    let places: BTreeSet<u32> = (7..13)
        .map(|draw| master.deck_place(draw).unwrap())
        .inspect(|place| assert_eq!(place.shuffle, 1))
        .map(|place| place.position)
        .collect();
    assert_eq!(places.len(), 6);
    assert_eq!(table.state.awaiting, Awaiting::Mulligan(First));

    // A card of the first hand is gone.
    table.act(First, Action::Keep);
    table.act(Second, Action::Keep);
    table.skip_to(Phase::FirstMain);
    let old_card = Action::PlayWellspring {
        position: 0,
        card: FIRE_SPRING,
    };
    assert_eq!(table.attempt(First, old_card), Err(Illegal::NotInHand));
}

#[test]
fn a_master_cannot_mulligan_down_to_an_empty_hand() {
    let mut table = Table::before_the_start_hands([40, 40]);
    for _ in 0..6 {
        table.act(First, Action::Mulligan);
    }
    assert_eq!(table.state.master(First).hand_size, 1);
    assert_eq!(
        table.attempt(First, Action::Mulligan),
        Err(Illegal::WrongTime)
    );
}
