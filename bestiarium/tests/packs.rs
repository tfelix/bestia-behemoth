//! Packs: two attackers that fight as one.

mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::state::{Phase, Seat::*};
use support::*;

#[test]
fn a_guard_stops_the_whole_pack_and_the_front_takes_the_damage() {
    let (mut table, pack, guards) = Table::with_armies(&[WOLF, SENTINEL], &[MAMMOTH]);
    let (wolf, sentinel) = (pack[0], pack[1]);
    table.skip_to(Phase::Attack);
    let pack_up = Action::FormPack {
        front: wolf,
        behind: sentinel,
    };
    table.act(First, pack_up);
    table.attack(&pack);
    table.guard(&[(guards[0], sentinel)]);
    table.skip_to(Phase::SecondMain);

    assert_eq!(table.health(Second), 20, "the guard stops both");
    assert!(!table.is_on_field(wolf), "the front takes the 5 damage");
    assert_eq!(table.state.field[&sentinel].damage, 0);
    assert_eq!(
        table.state.field[&guards[0]].damage, 3,
        "1 from the wolf, 2 from the sentinel"
    );
}

#[test]
fn an_unguarded_pack_hits_the_master_with_both() {
    let (mut table, pack, _) = Table::with_armies(&[WOLF, GRUNT], &[]);
    table.skip_to(Phase::Attack);
    table.act(
        First,
        Action::FormPack {
            front: pack[1],
            behind: pack[0],
        },
    );
    table.attack(&pack);
    table.clash();
    assert_eq!(table.health(Second), 17);
}

#[test]
fn a_pack_needs_the_keyword_and_attacks_together() {
    let (mut table, own, _) = Table::with_armies(&[GRUNT, GRUNT, WOLF], &[]);
    table.skip_to(Phase::Attack);
    let without_keyword = Action::FormPack {
        front: own[0],
        behind: own[1],
    };
    assert_eq!(
        table.attempt(First, without_keyword),
        Err(Illegal::BadAttacker(own[1]))
    );

    table.act(
        First,
        Action::FormPack {
            front: own[0],
            behind: own[2],
        },
    );
    let second_pack = Action::FormPack {
        front: own[1],
        behind: own[2],
    };
    assert_eq!(
        table.attempt(First, second_pack),
        Err(Illegal::BadAttacker(own[2]))
    );
    let alone = Action::Attack {
        attackers: vec![own[0]],
    };
    assert_eq!(
        table.attempt(First, alone),
        Err(Illegal::BadAttacker(own[2]))
    );
}

#[test]
fn the_one_behind_fights_on_when_the_front_falls_first() {
    // The Lancer guard has Pounce: it kills the wolf before the others strike.
    let (mut table, pack, guards) = Table::with_armies(&[WOLF, GRUNT], &[LANCER]);
    table.skip_to(Phase::Attack);
    table.act(
        First,
        Action::FormPack {
            front: pack[0],
            behind: pack[1],
        },
    );
    table.attack(&pack);
    table.guard(&[(guards[0], pack[0])]);
    table.clash();

    assert!(!table.is_on_field(pack[0]));
    assert!(table.is_on_field(pack[1]));
    assert!(!table.is_on_field(guards[0]));
    assert_eq!(table.health(Second), 20);
}
