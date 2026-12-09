mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::commit::{deck_list_commitment, seal};
use bestiarium::rules::RuleSet;
use bestiarium::state::{Outcome, Seat};
use bestiarium::transcript::{
    Bytes, Entry, Expected, Fault, Judgement, MasterKey, MatchLog, MatchSetup, Message,
    NotEvidence, PrivateDeck, Rejected, judge,
};
use support::bot::{BEACON, Master, SEASON_DECK, card_from_hand, fire_against_earth, first_hunt};

const DECK_SALT: [u8; 32] = [42; 32];
/// Entries of the three opening stages, two per stage.
const OPENING: usize = 6;

/// Both masters of a match with their keys, and the log they share.
struct Duel<'a> {
    rules: &'a RuleSet,
    setup: MatchSetup,
    masters: [Master; 2],
    log: MatchLog<'a>,
}

fn key(seat: Seat) -> MasterKey {
    MasterKey::from_seed(&[seat as u8 + 21; 32])
}

impl<'a> Duel<'a> {
    fn new(rules: &'a RuleSet) -> Self {
        let setup = MatchSetup {
            rules_hash: Bytes(rules.hash()),
            first_key: key(Seat::First).public(),
            second_key: key(Seat::Second).public(),
            deck_sizes: [40, 40],
            starts: Seat::First,
            beacon_round: 1,
        };
        let log = MatchLog::new(rules, setup.clone(), BEACON);
        Duel {
            rules,
            setup,
            masters: fire_against_earth(rules),
            log,
        }
    }

    /// The second master plays a deck that shuffles its grave back in.
    fn with_reshuffles(rules: &'a RuleSet) -> Self {
        let mut duel = Duel::new(rules);
        duel.masters[1] = Master::new(rules, Seat::Second, "Old Grove", SEASON_DECK);
        duel
    }

    fn master(&self, seat: Seat) -> &Master {
        &self.masters[seat as usize]
    }

    fn send(&mut self, seat: Seat, message: Message) -> Result<(), Rejected> {
        let entry = self.log.sign(&key(seat), seat, message);
        self.log.append(entry)
    }

    fn commit_message(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        Message::Commit {
            deck_list: Bytes(deck_list_commitment(&master.deck_list, &DECK_SALT)),
            secret: Bytes(seal(&master.secret)),
            public_value: Bytes(seal(&master.public)),
            chain_end: Bytes(master.chain.end()),
        }
    }

    fn close_message(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        Message::Close {
            secret: Bytes(master.secret),
            deck_list: master.deck_list.clone(),
            deck_salt: Bytes(DECK_SALT),
        }
    }

    fn open(&mut self) {
        for seat in [Seat::First, Seat::Second] {
            self.send(seat, self.commit_message(seat)).unwrap();
        }
        for seat in [Seat::First, Seat::Second] {
            let value = Bytes(self.master(seat).public);
            self.send(seat, Message::RevealPublic { value }).unwrap();
        }
        for seat in [Seat::First, Seat::Second] {
            let root = Bytes(self.master(seat).deck.root());
            self.send(seat, Message::DeckRoot { root }).unwrap();
        }
    }

    fn bot_move(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        let action = master.choose(self.rules, self.log.state());
        let own_state = self.log.state().master(seat);
        let reveal = card_from_hand(&action)
            .map(|(draw_number, _)| master.deck.reveal(own_state, draw_number).unwrap());
        Message::Move { action, reveal }
    }

    /// The message the awaited master owes: a move, or its part of a reshuffle.
    fn next_message(&mut self, seat: Seat) -> Message {
        match self.log.expected().unwrap() {
            Expected::Move => self.bot_move(seat),
            Expected::ChainLink => {
                let link = self.masters[seat as usize].chain.reveal_next().unwrap();
                self.masters[seat.other() as usize].latest_link = Some(link);
                Message::ChainLink { value: Bytes(link) }
            }
            Expected::DeckRoot => {
                let own_state = self.log.state().master(seat).clone();
                let master = &mut self.masters[seat as usize];
                let link = master.latest_link.take().unwrap();
                master.deck.reshuffle(&own_state, &link);
                Message::DeckRoot {
                    root: Bytes(master.deck.root()),
                }
            }
            other => panic!("{other:?} is not part of the play"),
        }
    }

    fn play_out(&mut self) {
        while self.log.state().outcome.is_none() {
            self.play_one();
        }
    }

    fn play_one(&mut self) {
        let seat = self.log.awaited().unwrap();
        let message = self.next_message(seat);
        self.send(seat, message).unwrap();
    }

    fn play_until(&mut self, expected: Expected) {
        while self.log.expected() != Some(expected) {
            assert!(
                self.log.state().outcome.is_none(),
                "the match ended before {expected:?}"
            );
            self.play_one();
        }
    }

    fn close(&mut self) {
        for seat in [Seat::First, Seat::Second] {
            self.send(seat, self.close_message(seat)).unwrap();
        }
    }

    fn judge(&self, entries: &[Entry]) -> Result<Judgement, NotEvidence> {
        judge(self.rules, &self.setup, BEACON, entries)
    }

    /// The judgement after `seat` signs `message` on top of the log as it is.
    fn judge_with(&self, seat: Seat, message: Message) -> Result<Judgement, NotEvidence> {
        let mut entries = self.log.entries().to_vec();
        entries.push(self.log.sign(&key(seat), seat, message));
        self.judge(&entries)
    }

    fn cheated(&self, seat: Seat, fault: Fault) -> Result<Judgement, NotEvidence> {
        Ok(Judgement::Cheated {
            seat,
            fault,
            entry: self.log.entries().len(),
        })
    }
}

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
    while !matches!(
        duel.bot_move(duel.log.awaited().unwrap()),
        Message::Move {
            reveal: Some(_),
            ..
        }
    ) {
        let seat = duel.log.awaited().unwrap();
        duel.send(seat, duel.bot_move(seat)).unwrap();
    }
    let seat = duel.log.awaited().unwrap();
    let Message::Move {
        action,
        reveal: Some(honest),
    } = duel.bot_move(seat)
    else {
        unreachable!()
    };

    let without_proof = Message::Move {
        action: action.clone(),
        reveal: None,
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
fn a_reshuffle_waits_for_the_opponents_chain_link_and_then_for_the_new_root() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until(Expected::ChainLink);
    assert_eq!(duel.log.awaited(), Some(Seat::First));

    let pass = Message::Move {
        action: Action::Pass,
        reveal: None,
    };
    assert_eq!(
        duel.judge_with(Seat::First, pass),
        duel.cheated(Seat::First, Fault::UnexpectedMessage)
    );
    let invented = Message::ChainLink {
        value: Bytes([99; 32]),
    };
    assert_eq!(
        duel.judge_with(Seat::First, invented),
        duel.cheated(Seat::First, Fault::WrongOpening)
    );

    duel.play_one();
    assert_eq!(duel.log.expected(), Some(Expected::DeckRoot));
    assert_eq!(duel.log.awaited(), Some(Seat::Second));
}

#[test]
fn a_master_can_concede_instead_of_answering_a_reshuffle() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until(Expected::ChainLink);
    let concede = Message::Move {
        action: Action::Concede,
        reveal: None,
    };
    duel.send(Seat::Second, concede).unwrap();
    assert_eq!(duel.log.expected(), Some(Expected::Close));
}

#[test]
fn a_reshuffled_order_that_is_not_the_shuffle_is_found_when_the_secret_is_opened() {
    let rules = first_hunt();
    let mut duel = Duel::with_reshuffles(&rules);
    duel.open();
    duel.play_until(Expected::DeckRoot);
    // The cheat shuffles with a value of its own choice, not with the opponent's link.
    duel.masters[1].latest_link = Some([99; 32]);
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
    duel.play_until(Expected::DeckRoot);
    let drawn_before = duel.log.state().master(Seat::Second).drawn;
    let old_deck = Master::new(&rules, Seat::Second, "Old Grove", SEASON_DECK).deck;

    loop {
        let seat = duel.log.awaited().unwrap();
        let message = duel.next_message(seat);
        if let Message::Move {
            action,
            reveal: Some(_),
        } = &message
            && let Some((draw_number, card)) = card_from_hand(action)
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
