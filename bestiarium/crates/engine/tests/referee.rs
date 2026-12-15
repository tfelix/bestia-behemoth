mod support;

use bestiarium::action::{Action, Illegal};
use bestiarium::rules::RuleSet;
use bestiarium::state::{Outcome, Seat};
use bestiarium::transcript::{ClockRules, Fault, Message, Referee, Refused, Verdict};
use support::bot::{BEACON, first_hunt};
use support::duel::{Duel, key};

const SECOND: u64 = 1000;
const CLOCK: ClockRules = ClockRules {
    bank_ms: 60 * SECOND,
    increment_ms: 5 * SECOND,
};
const START: u64 = 1_000_000;
const CONCEDE: Message = Message::Move {
    action: Action::Concede,
    reveal: None,
    link: None,
};
const PASS: Message = Message::Move {
    action: Action::Pass,
    reveal: None,
    link: None,
};

/// Two bot masters whose entries all go through a referee.
struct Table<'a> {
    duel: Duel<'a>,
    referee: Referee<'a>,
    now: u64,
}

impl<'a> Table<'a> {
    fn new(rules: &'a RuleSet) -> Self {
        let duel = Duel::new(rules);
        let referee = Referee::new(rules, duel.setup.clone(), BEACON, CLOCK, START);
        Table {
            duel,
            referee,
            now: START,
        }
    }

    /// The awaited master thinks for `thinks_ms` and then sends the next honest message.
    fn next(&mut self, thinks_ms: u64) -> Verdict {
        self.now += thinks_ms;
        self.duel.send_next();
        let entry = self.duel.log.entries().last().unwrap().clone();
        self.referee.receive(entry, self.now).unwrap()
    }

    fn play_out(&mut self, thinks_ms: u64) -> Verdict {
        loop {
            let verdict = self.next(thinks_ms);
            if !matches!(verdict, Verdict::Running { .. }) {
                return verdict;
            }
        }
    }

    fn awaited(&mut self) -> Seat {
        match self.referee.verdict(self.now) {
            Verdict::Running { awaited, .. } => awaited,
            ended => panic!("the match is over: {ended:?}"),
        }
    }
}

#[test]
fn an_honest_match_in_time_ends_with_its_result() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    let verdict = table.play_out(2 * SECOND);
    assert_eq!(verdict, Verdict::Finished(Outcome::Won(Seat::Second)));
    assert_eq!(verdict.outcome(), Some(Outcome::Won(Seat::Second)));
    assert_eq!(table.referee.entries(), table.duel.log.entries());
}

#[test]
fn a_master_who_sends_nothing_loses_at_the_deadline() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    table.next(SECOND);
    let Verdict::Running {
        awaited,
        deadline_ms,
    } = table.referee.verdict(table.now)
    else {
        panic!("the match just began")
    };
    assert_eq!(deadline_ms, table.now + CLOCK.bank_ms);
    assert!(matches!(
        table.referee.verdict(deadline_ms - 1),
        Verdict::Running { .. }
    ));

    let verdict = table.referee.verdict(deadline_ms);
    assert_eq!(verdict, Verdict::TimedOut(awaited));
    assert_eq!(verdict.outcome(), Some(Outcome::Won(awaited.other())));
    assert_eq!(table.referee.time_left_ms(awaited, deadline_ms), 0);
}

#[test]
fn an_entry_after_the_deadline_is_too_late() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    let awaited = table.awaited();
    table.duel.send_next();
    let late = table.duel.log.entries().last().unwrap().clone();

    let after_deadline = START + CLOCK.bank_ms + 1;
    assert_eq!(
        table.referee.receive(late, after_deadline),
        Err(Refused::MatchIsOver)
    );
    assert_eq!(
        table.referee.verdict(after_deadline),
        Verdict::TimedOut(awaited)
    );
    assert!(table.referee.entries().is_empty());
}

#[test]
fn only_the_awaited_masters_time_runs_and_an_answer_adds_the_increment() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    let first = table.awaited();
    table.next(20 * SECOND);

    let left = |table: &Table, seat| table.referee.time_left_ms(seat, table.now);
    assert_eq!(left(&table, first), 45 * SECOND);
    assert_eq!(left(&table, first.other()), 60 * SECOND);

    // A fast answer never fills the bank above its start.
    table.next(SECOND);
    assert_eq!(left(&table, first.other()), 60 * SECOND);
}

#[test]
fn many_slow_answers_use_up_the_bank() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    let slow = 20 * SECOND;
    // Each slow answer costs 15 s more than the increment gives back.
    loop {
        let awaited = table.awaited();
        let left = table.referee.time_left_ms(Seat::First, table.now);
        if awaited == Seat::First && left < slow {
            let verdict = table.referee.verdict(table.now + left);
            assert_eq!(verdict, Verdict::TimedOut(Seat::First));
            return;
        }
        table.next(if awaited == Seat::First { slow } else { SECOND });
    }
}

#[test]
fn a_master_who_does_not_open_the_secret_after_the_play_loses_on_time() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    while table.duel.log.state().outcome.is_none() {
        table.next(SECOND);
    }
    // The first seat must open first, whoever won the play.
    let Verdict::Running {
        awaited,
        deadline_ms,
    } = table.referee.verdict(table.now)
    else {
        panic!("the match waits for both masters to close")
    };
    assert_eq!(awaited, Seat::First);
    table.next(SECOND);
    assert_eq!(table.awaited(), Seat::Second);
    let verdict = table.referee.verdict(deadline_ms + CLOCK.bank_ms);
    assert_eq!(verdict, Verdict::TimedOut(Seat::Second));
    assert_eq!(verdict.outcome(), Some(Outcome::Won(Seat::First)));
}

#[test]
fn a_signed_illegal_entry_ends_the_match_for_good() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    for _ in 0..support::duel::OPENING {
        table.next(SECOND);
    }
    let cheat = table.awaited();
    let attack = Message::Move {
        action: Action::Attack { attackers: vec![] },
        reveal: None,
        link: None,
    };
    let entry = table.duel.log.sign(&key(cheat), cheat, attack);
    let cheated = Verdict::Cheated {
        seat: cheat,
        fault: Fault::IllegalMove(Illegal::NotAwaited),
        entry: support::duel::OPENING,
    };
    assert_eq!(table.referee.receive(entry, table.now), Ok(cheated));
    assert_eq!(cheated.outcome(), Some(Outcome::Won(cheat.other())));

    table.duel.send_next();
    let honest = table.duel.log.entries().last().unwrap().clone();
    assert_eq!(
        table.referee.receive(honest, table.now),
        Err(Refused::MatchIsOver)
    );
    assert_eq!(
        table.referee.verdict(table.now + 10 * CLOCK.bank_ms),
        cheated
    );
}

#[test]
fn an_entry_that_somebody_else_signed_changes_nothing() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    for _ in 0..support::duel::OPENING {
        table.next(SECOND);
    }
    let awaited = table.awaited();
    let forged = table.duel.log.sign(&key(awaited.other()), awaited, PASS);
    assert_eq!(
        table.referee.receive(forged, table.now),
        Err(Refused::BadSignature)
    );
    assert!(matches!(table.next(SECOND), Verdict::Running { .. }));
}

#[test]
fn a_master_who_signs_two_entries_after_the_same_entry_is_a_cheat() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    for _ in 0..support::duel::OPENING {
        table.next(SECOND);
    }
    let cheat = table.awaited();
    let fork = table.duel.log.sign(&key(cheat), cheat, CONCEDE);
    let first_entry = table.referee.entries().len();
    table.next(SECOND);
    table.next(SECOND);

    let cheated = Verdict::Cheated {
        seat: cheat,
        fault: Fault::TwoEntries,
        entry: first_entry,
    };
    assert_eq!(table.referee.receive(fork, table.now), Ok(cheated));
}

#[test]
fn an_accepted_entry_that_arrives_again_or_a_forged_second_entry_is_only_refused() {
    let rules = first_hunt();
    let mut table = Table::new(&rules);
    for _ in 0..support::duel::OPENING {
        table.next(SECOND);
    }
    let seat = table.awaited();
    let forged_fork = table.duel.log.sign(&key(seat.other()), seat, CONCEDE);
    table.next(SECOND);
    let again = table.referee.entries().last().unwrap().clone();

    assert_eq!(
        table.referee.receive(again, table.now),
        Err(Refused::DoesNotFollow)
    );
    assert_eq!(
        table.referee.receive(forged_fork, table.now),
        Err(Refused::DoesNotFollow)
    );
    assert!(matches!(table.next(SECOND), Verdict::Running { .. }));
}
