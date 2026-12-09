mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::commit::{ShuffledDeck, deck_list_commitment, seal};
use bestiarium::rules::RuleSet;
use bestiarium::state::{Outcome, Seat};
use bestiarium::transcript::{
    Bytes, Entry, Fault, Judgement, MasterKey, MatchLog, MatchSetup, Message, NotEvidence,
    Rejected, judge,
};
use support::bot::{BEACON, Master, card_from_hand, fire_against_earth, first_hunt};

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
        let reveal =
            card_from_hand(&action).map(|(position, _)| master.deck.reveal(position).unwrap());
        Message::Move { action, reveal }
    }

    fn play_out(&mut self) {
        while self.log.state().outcome.is_none() {
            let seat = self.log.awaited().unwrap();
            self.send(seat, self.bot_move(seat)).unwrap();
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
    cheat.deck = ShuffledDeck::shuffle(&cheat.deck_list, &cheat.secret, &[12; 32], BEACON, 1);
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
