mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::state::{Outcome, Seat};
use bestiarium::transcript::{
    Bytes, Entry, Expected, Fault, Judgement, MatchLog, Message, NotEvidence, PrivateDeck, Rejected,
};
use support::bot::{BEACON, Master, SEASON_DECK, first_hunt};
use support::duel::{Duel, OPENING, key};

const VECTOR_PATH: &str = concat!(
    env!("CARGO_MANIFEST_DIR"),
    "/../../vectors/first-signed-match.json"
);

#[test]
fn an_honest_match_is_judged_as_finished_also_after_a_round_trip_through_json() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    duel.play_out();
    assert_eq!(
        duel.log.outcome(),
        None,
        "no result before both masters closed"
    );
    for seat in [Seat::First, Seat::Second] {
        duel.send(seat, duel.close_message(seat)).unwrap();
    }
    let won = Outcome::Won(Seat::Second);
    assert_eq!(duel.log.outcome(), Some(won));
    assert_eq!(duel.log.awaited(), None);

    let json = serde_json::to_string(duel.log.entries()).unwrap();
    let received: Vec<Entry> = serde_json::from_str(&json).unwrap();
    assert_eq!(duel.judge(&received), Ok(Judgement::Finished(won)));
}

#[test]
fn entries_that_stop_early_name_the_master_who_must_send() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    assert_eq!(duel.judge(&[]), Ok(Judgement::Waiting(Seat::First)));
    duel.open();
    duel.play_out();
    let entries = duel.log.entries();
    assert_eq!(
        duel.judge(&entries[..1]),
        Ok(Judgement::Waiting(Seat::Second))
    );
    // The match is decided, and still the loser cannot escape by not opening the deck.
    assert_eq!(duel.judge(entries), Ok(Judgement::Waiting(Seat::First)));
}

#[test]
fn a_changed_entry_is_no_evidence() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    duel.play_out();
    let mut entries = duel.log.entries().to_vec();
    let forged = OPENING + 3;
    entries[forged].message = Message::Move {
        action: Action::Concede,
        reveal: None,
        link: None,
    };
    assert_eq!(duel.judge(&entries), Err(NotEvidence { entry: forged }));
}

#[test]
fn an_entry_signed_with_the_other_masters_name_is_refused() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.send(Seat::First, duel.commit_message(Seat::First))
        .unwrap();
    let in_seconds_name = duel.log.sign(
        &key(Seat::First),
        Seat::Second,
        duel.commit_message(Seat::Second),
    );
    assert_eq!(
        duel.log.append(in_seconds_name),
        Err(Rejected::BadSignature)
    );
}

#[test]
fn an_entry_of_another_match_does_not_link() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    let mut other = Duel::new(&rules);
    other.setup.beacon_round = 2;
    other.log = MatchLog::new(&rules, other.setup.clone(), BEACON);

    let foreign = other.log.sign(
        &key(Seat::First),
        Seat::First,
        other.commit_message(Seat::First),
    );
    assert_eq!(duel.log.append(foreign), Err(Rejected::BrokenLink));
}

#[test]
fn a_signed_illegal_move_proves_the_cheat() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    // Dawn of the first turn: no Bestia can attack, and nobody is asked for attackers.
    let attack = Message::Move {
        action: Action::Attack { attackers: vec![] },
        reveal: None,
        link: None,
    };
    assert_eq!(
        duel.judge_with(Seat::First, attack),
        duel.cheated(Seat::First, Fault::IllegalMove(Illegal::NotAwaited))
    );
}

#[test]
fn a_move_out_of_turn_proves_the_cheat() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    let pass = Message::Move {
        action: Action::Pass,
        reveal: None,
        link: None,
    };
    assert_eq!(
        duel.judge_with(Seat::Second, pass),
        duel.cheated(Seat::Second, Fault::OutOfTurn)
    );
}

#[test]
fn a_card_that_is_not_at_its_deck_position_proves_the_cheat() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    let plays_a_card = |duel: &Duel| {
        let next = duel.bot_move(duel.log.awaited().unwrap());
        matches!(
            next,
            Message::Move {
                reveal: Some(_),
                ..
            }
        )
    };
    duel.play_until(Expected::Move);
    while !plays_a_card(&duel) {
        duel.send_next();
        duel.play_until(Expected::Move);
    }
    let seat = duel.log.awaited().unwrap();
    let Message::Move {
        action,
        reveal: Some(honest),
        ..
    } = duel.bot_move(seat)
    else {
        unreachable!()
    };

    let without_proof = Message::Move {
        action: action.clone(),
        reveal: None,
        link: None,
    };
    assert_eq!(
        duel.judge_with(seat, without_proof),
        duel.cheated(seat, Fault::BadReveal)
    );

    let Action::PlayWellspring { position, .. } = action else {
        panic!("the bot plays a wellspring first")
    };
    let wished = rules
        .cards()
        .find(|card| card.name == "Magma Titan")
        .unwrap()
        .id;
    let wished_card = Message::Move {
        action: Action::PlayWellspring {
            position,
            card: wished,
        },
        reveal: Some(bestiarium::commit::CardReveal {
            card: wished,
            ..honest
        }),
        link: None,
    };
    assert_eq!(
        duel.judge_with(seat, wished_card),
        duel.cheated(seat, Fault::BadReveal)
    );
}

#[test]
fn a_wrong_public_value_proves_the_cheat() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    for seat in [Seat::First, Seat::Second] {
        duel.send(seat, duel.commit_message(seat)).unwrap();
    }
    let swapped = Message::RevealPublic {
        value: Bytes([99; 32]),
    };
    assert_eq!(
        duel.judge_with(Seat::First, swapped),
        duel.cheated(Seat::First, Fault::WrongOpening)
    );
}

#[test]
fn a_deck_order_that_is_not_the_shuffle_is_found_when_the_secret_is_opened() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    let cheat = &mut duel.masters[0];
    // The cheat commits to the order of another shuffle. Every card it plays is still proven.
    cheat.deck = PrivateDeck::new(&cheat.deck_list, &cheat.secret, &[99; 32], BEACON);
    duel.open();
    duel.play_out();
    assert_eq!(
        duel.judge_with(Seat::First, duel.close_message(Seat::First)),
        duel.cheated(Seat::First, Fault::DishonestShuffle)
    );
}

#[test]
fn another_deck_than_the_committed_one_is_found_at_the_end() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    duel.play_out();
    let Message::Close {
        secret,
        mut deck_list,
        deck_salt,
    } = duel.close_message(Seat::First)
    else {
        unreachable!()
    };
    deck_list[0] = deck_list[39];
    let other_deck = Message::Close {
        secret,
        deck_list,
        deck_salt,
    };
    assert_eq!(
        duel.judge_with(Seat::First, other_deck),
        duel.cheated(Seat::First, Fault::WrongOpening)
    );
}

#[test]
fn a_message_of_a_later_stage_is_refused_and_the_log_stays_as_it_was() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    let early = Message::DeckRoot {
        root: Bytes([0; 32]),
    };
    assert_eq!(
        duel.send(Seat::First, early),
        Err(Rejected::Fault(Seat::First, Fault::UnexpectedMessage))
    );
    assert!(duel.log.entries().is_empty());
    duel.open();
    assert_eq!(duel.log.entries().len(), OPENING);
}

#[test]
fn nothing_is_added_after_the_match_is_closed() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    duel.send(
        Seat::First,
        Message::Move {
            action: Action::Concede,
            reveal: None,
            link: None,
        },
    )
    .unwrap();
    for seat in [Seat::First, Seat::Second] {
        duel.send(seat, duel.close_message(seat)).unwrap();
    }
    assert_eq!(duel.log.outcome(), Some(Outcome::Won(Seat::Second)));
    let pass = Message::Move {
        action: Action::Pass,
        reveal: None,
        link: None,
    };
    assert_eq!(duel.send(Seat::First, pass), Err(Rejected::MatchIsOver));
}

#[test]
fn a_match_with_reshuffles_is_judged_as_finished() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_out();
    duel.close();

    let reshuffles = duel.log.state().master(Seat::Second).reshuffles.len();
    assert!(reshuffles >= 2, "only {reshuffles} reshuffles");
    assert!(matches!(
        duel.judge(duel.log.entries()),
        Ok(Judgement::Finished(_))
    ));
}

#[test]
fn a_draw_waits_for_the_opponents_chain_link_before_anyone_moves() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    while !(duel.log.expected() == Some(Expected::ChainLink) && duel.log.owes_deck_root().is_none())
    {
        duel.send_next();
    }
    let giver = duel.log.awaited().unwrap();
    let taker = giver.other();
    assert!(!duel.log.state().master(taker).to_pick.is_empty());

    let pass = || Message::Move {
        action: Action::Pass,
        reveal: None,
        link: None,
    };
    assert_eq!(
        duel.judge_with(giver, pass()),
        duel.cheated(giver, Fault::UnexpectedMessage)
    );
    assert_eq!(
        duel.judge_with(taker, pass()),
        duel.cheated(taker, Fault::OutOfTurn)
    );
    let invented = Message::ChainLink {
        value: Bytes([99; 32]),
    };
    assert_eq!(
        duel.judge_with(giver, invented),
        duel.cheated(giver, Fault::WrongOpening)
    );

    duel.send_next();
    assert!(duel.log.state().master(taker).to_pick.is_empty());
    assert_eq!(duel.log.expected(), Some(Expected::Move));
}

#[test]
fn the_move_that_makes_the_opponent_draw_carries_the_chain_link() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    let mut message = loop {
        let seat = duel.log.awaited().unwrap();
        let message = duel.next_message(seat);
        if matches!(message, Message::Move { link: Some(_), .. }) {
            break message;
        }
        duel.send(seat, message).unwrap();
    };
    let mover = duel.log.awaited().unwrap();
    let Message::Move { link, .. } = &mut message else {
        unreachable!()
    };
    let honest_link = link.replace(Bytes([99; 32]));
    assert_eq!(
        duel.judge_with(mover, message.clone()),
        duel.cheated(mover, Fault::WrongOpening)
    );

    let Message::Move { link, .. } = &mut message else {
        unreachable!()
    };
    *link = honest_link;
    duel.send(mover, message).unwrap();
    assert_eq!(duel.log.expected(), Some(Expected::Move));
    assert!(duel.log.state().master(mover.other()).to_pick.is_empty());
}

#[test]
fn a_move_that_needs_no_chain_link_must_not_carry_one() {
    let rules = first_hunt();
    let mut duel = Duel::new(&rules);
    duel.open();
    duel.play_until(Expected::Move);
    let seat = duel.log.awaited().unwrap();
    let Message::Move { action, reveal, .. } = duel.next_message(seat) else {
        unreachable!()
    };
    assert!(!duel.log.link_follows(seat, &action));
    let with_link = Message::Move {
        action,
        reveal,
        link: Some(Bytes(
            duel.masters[seat as usize].chain.reveal_next().unwrap(),
        )),
    };
    assert_eq!(
        duel.judge_with(seat, with_link),
        duel.cheated(seat, Fault::UnexpectedMessage)
    );
}

#[test]
fn a_reshuffle_waits_for_the_new_root_of_its_owner() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until_reshuffle();
    assert_eq!(duel.log.expected(), Some(Expected::DeckRoot));
    assert_eq!(duel.log.awaited(), Some(Seat::Second));

    let link = Message::ChainLink {
        value: Bytes(duel.masters[0].chain.reveal_next().unwrap()),
    };
    assert_eq!(
        duel.judge_with(Seat::First, link),
        duel.cheated(Seat::First, Fault::OutOfTurn)
    );
    duel.send_next();
    assert_eq!(duel.log.owes_deck_root(), None);
}

#[test]
fn a_master_can_concede_instead_of_answering_a_reshuffle() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until_reshuffle();
    let concede = Message::Move {
        action: Action::Concede,
        reveal: None,
        link: None,
    };
    duel.send(Seat::Second, concede).unwrap();
    assert_eq!(duel.log.expected(), Some(Expected::Close));
}

#[test]
fn a_reshuffled_order_that_is_not_the_shuffle_is_found_when_the_secret_is_opened() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until_reshuffle();
    // The cheat shuffles with a value of its own choice, not with the opponent's public value.
    duel.masters[1].opponent_public = [99; 32];
    duel.play_out();
    duel.send(Seat::First, duel.close_message(Seat::First))
        .unwrap();
    assert_eq!(
        duel.judge_with(Seat::Second, duel.close_message(Seat::Second)),
        duel.cheated(Seat::Second, Fault::DishonestShuffle)
    );
}

#[test]
fn a_card_drawn_after_a_reshuffle_is_not_proven_by_the_old_order() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until_reshuffle();
    let drawn_before = duel.log.state().master(Seat::Second).drawn;
    let old_deck = Master::new(&rules, Seat::Second, "Old Grove", SEASON_DECK).deck;

    loop {
        let seat = duel.log.awaited().unwrap();
        let message = duel.next_message(seat);
        if let Message::Move {
            action,
            reveal: Some(_),
            link: None,
        } = &message
            && let Some((draw_number, card)) = action.shown_card()
            && seat == Seat::Second
            && draw_number >= drawn_before
        {
            // Position 0 of the old order, claimed to be the card that was played.
            let before_reshuffle = duel.log.state().master(Seat::Second).clone();
            let mut old_proof = old_deck.reveal(&before_reshuffle, 0).unwrap();
            old_proof.card = card;
            let forged = Message::Move {
                action: action.clone(),
                reveal: Some(old_proof),
                link: None,
            };
            assert_eq!(
                duel.judge_with(seat, forged),
                duel.cheated(seat, Fault::BadReveal)
            );
            return;
        }
        duel.send(seat, message).unwrap();
    }
}

/// The conformance vector for other hosts of the referee: a whole signed match with reshuffles.
/// Write the file again with `BLESS=1 cargo test --test transcript`.
#[test]
fn a_signed_match_equals_the_recorded_one() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_out();
    duel.close();

    // One entry per line keeps the diff of a new recording readable.
    let entries: Vec<String> = duel
        .log
        .entries()
        .iter()
        .map(|entry| serde_json::to_string(entry).unwrap())
        .collect();
    let played = format!(
        "{{\n\"setup\": {},\n\"beacon\": {},\n\"outcome\": {},\n\"entries\": [\n{}\n]\n}}\n",
        serde_json::to_string(&duel.setup).unwrap(),
        serde_json::to_string(&Bytes(*BEACON)).unwrap(),
        serde_json::to_string(&duel.log.outcome()).unwrap(),
        entries.join(",\n"),
    );
    if std::env::var_os("BLESS").is_some() {
        std::fs::write(VECTOR_PATH, &played).unwrap();
    }
    let recorded = std::fs::read_to_string(VECTOR_PATH).unwrap();
    assert!(
        played == recorded,
        "the signed match changed: bless a new one"
    );
}
