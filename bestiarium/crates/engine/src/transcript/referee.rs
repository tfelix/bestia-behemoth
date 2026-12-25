use super::entry::{Entry, MatchSetup};
use super::log::{Fault, MatchLog, Rejected};
use crate::rules::RuleSet;
use crate::state::{Outcome, Seat};
use serde::{Deserialize, Serialize};

/// A chess clock. A master's time runs while the match waits for that master's message.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ClockRules {
    /// The time each master starts with, and the most a master can hold.
    pub bank_ms: u64,
    /// Added to a master's time for every message sent in time.
    pub increment_ms: u64,
}

/// What the referee says about the match right now.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Verdict {
    /// `awaited` loses if no message arrives before `deadline_ms`.
    Running {
        awaited: Seat,
        deadline_ms: u64,
    },
    Finished(Outcome),
    /// The entry with this index is signed by `seat` and breaks the rules. For
    /// [`Fault::TwoEntries`] it is the first of the two.
    Cheated {
        seat: Seat,
        fault: Fault,
        entry: usize,
    },
    TimedOut(Seat),
}

impl Verdict {
    /// The result of the match. A master who cheats or runs out of time loses.
    pub fn outcome(self) -> Option<Outcome> {
        match self {
            Verdict::Running { .. } => None,
            Verdict::Finished(outcome) => Some(outcome),
            Verdict::Cheated { seat, .. } | Verdict::TimedOut(seat) => {
                Some(Outcome::Won(seat.other()))
            }
        }
    }
}

/// Why the referee did not take an entry. The match goes on as if it never arrived.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Refused {
    MatchIsOver,
    /// Not signed by its seat, so anybody could have made it.
    BadSignature,
    /// Does not follow the newest entry the referee has.
    DoesNotFollow,
}

/// Stands between the two masters: every entry goes through the referee, who checks it, stops the
/// clock and passes it on. The referee has no clock of its own. The caller reads the time, in
/// milliseconds from any fixed point, and hands it in.
pub struct Referee<'a> {
    log: MatchLog<'a>,
    clock: ClockRules,
    time_left_ms: [u64; 2],
    /// Since when the match waits for the awaited master.
    waiting_since_ms: u64,
    /// The verdict that ended the match by cheat or time. It never changes again.
    ended_early: Option<Verdict>,
}

impl<'a> Referee<'a> {
    pub fn new(
        rules: &'a RuleSet,
        setup: MatchSetup,
        beacon: &[u8],
        clock: ClockRules,
        now_ms: u64,
    ) -> Self {
        Referee {
            log: MatchLog::new(rules, setup, beacon),
            clock,
            time_left_ms: [clock.bank_ms; 2],
            waiting_since_ms: now_ms,
            ended_early: None,
        }
    }

    /// The match as the accepted entries tell it.
    pub fn log(&self) -> &MatchLog<'a> {
        &self.log
    }

    /// The entries that were accepted. They are the evidence for the verdict.
    pub fn entries(&self) -> &[Entry] {
        self.log.entries()
    }

    pub fn time_left_ms(&self, seat: Seat, now_ms: u64) -> u64 {
        if self.ended_early == Some(Verdict::TimedOut(seat)) {
            return 0;
        }
        let left = self.time_left_ms[seat as usize];
        match self.log.awaited() {
            Some(awaited) if awaited == seat && self.ended_early.is_none() => {
                left.saturating_sub(self.waited_ms(now_ms))
            }
            _ => left,
        }
    }

    pub fn verdict(&mut self, now_ms: u64) -> Verdict {
        if let Some(ended) = self.ended_early {
            return ended;
        }
        if let Some(outcome) = self.log.outcome() {
            return Verdict::Finished(outcome);
        }
        let awaited = self
            .log
            .awaited()
            .expect("a match without an outcome awaits a master");
        let deadline_ms = self.waiting_since_ms + self.time_left_ms[awaited as usize];
        if now_ms >= deadline_ms {
            return self.end_early(Verdict::TimedOut(awaited));
        }
        Verdict::Running {
            awaited,
            deadline_ms,
        }
    }

    /// Takes an entry that arrived at `now_ms`. An entry that arrives after the deadline is too
    /// late, whatever it holds.
    pub fn receive(&mut self, entry: Entry, now_ms: u64) -> Result<Verdict, Refused> {
        self.receive_by(MatchLog::append, entry, now_ms)
    }

    /// For a host that signs for both masters, see [`MatchLog::append_own`].
    pub(crate) fn receive_own(&mut self, entry: Entry, now_ms: u64) -> Result<Verdict, Refused> {
        self.receive_by(MatchLog::append_own, entry, now_ms)
    }

    fn receive_by(
        &mut self,
        append: fn(&mut MatchLog<'a>, Entry) -> Result<(), Rejected>,
        entry: Entry,
        now_ms: u64,
    ) -> Result<Verdict, Refused> {
        let Verdict::Running { awaited, .. } = self.verdict(now_ms) else {
            return Err(Refused::MatchIsOver);
        };
        let index = self.log.entries().len();
        let refused = entry.clone();
        match append(&mut self.log, entry) {
            Ok(()) => {
                self.stop_clock_of(awaited, now_ms);
                Ok(self.verdict(now_ms))
            }
            Err(Rejected::Fault(seat, fault)) => Ok(self.end_early(Verdict::Cheated {
                seat,
                fault,
                entry: index,
            })),
            Err(Rejected::BadSignature) => Err(Refused::BadSignature),
            Err(Rejected::BrokenLink) => match self.second_entry_of_its_master(&refused) {
                Some(first) => {
                    let (seat, fault) = (refused.seat, Fault::TwoEntries);
                    Ok(self.end_early(Verdict::Cheated {
                        seat,
                        fault,
                        entry: first,
                    }))
                }
                None => Err(Refused::DoesNotFollow),
            },
            Err(Rejected::MatchIsOver) => Err(Refused::MatchIsOver),
        }
    }

    /// A master who signs two histories could show each one to a different audience. The index
    /// is the accepted entry that `entry` tries to replace.
    fn second_entry_of_its_master(&self, entry: &Entry) -> Option<usize> {
        let replaces = |accepted: &Entry| {
            accepted.seat == entry.seat
                && accepted.previous == entry.previous
                && accepted.hash() != entry.hash()
        };
        let first = self.log.entries().iter().position(replaces)?;
        self.log.is_signed_by_its_seat(entry).then_some(first)
    }

    fn stop_clock_of(&mut self, awaited: Seat, now_ms: u64) {
        let left_ms = self.time_left_ms[awaited as usize].saturating_sub(self.waited_ms(now_ms));
        let refilled_ms = (left_ms + self.clock.increment_ms).min(self.clock.bank_ms);
        self.time_left_ms[awaited as usize] = refilled_ms;
        self.waiting_since_ms = now_ms;
    }

    fn waited_ms(&self, now_ms: u64) -> u64 {
        now_ms.saturating_sub(self.waiting_since_ms)
    }

    fn end_early(&mut self, verdict: Verdict) -> Verdict {
        self.ended_early = Some(verdict);
        verdict
    }
}
