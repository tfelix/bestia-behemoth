use super::entry::{Entry, MasterKey, MatchSetup, Message};
use crate::action::{Action, Illegal};
use crate::commit::{CardReveal, Digest, deck_list_commitment, is_honest_shuffle, seal};
use crate::kernel::{start, step};
use crate::rules::RuleSet;
use crate::state::{GameState, Outcome, Seat};

/// The entries of one match that were checked so far, and what they add up to.
pub struct MatchLog<'a> {
    rules: &'a RuleSet,
    setup: MatchSetup,
    beacon: Vec<u8>,
    entries: Vec<Entry>,
    head: Digest,
    progress: Progress,
}

/// Why an entry was not added to the log.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Rejected {
    MatchIsOver,
    /// The entry does not follow the last one. It may belong to another match or another history.
    BrokenLink,
    BadSignature,
    /// The entry is signed and in place, and its content breaks the rules: proof against `Seat`.
    Fault(Seat, Fault),
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Fault {
    OutOfTurn,
    /// The message does not belong to the current stage of the match.
    UnexpectedMessage,
    /// A revealed value is not the one committed to.
    WrongOpening,
    /// A card from the hand without the proof of its deck position, or with a wrong one.
    BadReveal,
    IllegalMove(Illegal),
    IllegalDeck,
    DishonestShuffle,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Stage {
    Commit,
    RevealPublic,
    DeckRoot,
    Play,
    Close,
    Done,
}

#[derive(Clone, Copy, Default)]
struct Commitments {
    deck_list: Digest,
    secret: Digest,
    public_value: Digest,
}

/// Everything the entries so far have established. A new entry is checked on a copy.
#[derive(Clone)]
struct Progress {
    stage: Stage,
    /// Who sends next in a stage where the first seat goes before the second.
    stage_turn: Seat,
    commitments: [Commitments; 2],
    public_values: [Digest; 2],
    deck_roots: [Digest; 2],
    state: GameState,
}

impl<'a> MatchLog<'a> {
    /// `beacon` is the value of the round named in the setup.
    pub fn new(rules: &'a RuleSet, setup: MatchSetup, beacon: &[u8]) -> Self {
        let progress = Progress {
            stage: Stage::Commit,
            stage_turn: Seat::First,
            commitments: [Commitments::default(); 2],
            public_values: [[0; 32]; 2],
            deck_roots: [[0; 32]; 2],
            state: start(rules, setup.deck_sizes, setup.starts),
        };
        MatchLog {
            rules,
            head: setup.id(),
            setup,
            beacon: beacon.to_vec(),
            entries: Vec::new(),
            progress,
        }
    }

    /// The master whose message the match waits for. A referee with a clock lets this master
    /// lose when the time is up.
    pub fn awaited(&self) -> Option<Seat> {
        match self.progress.stage {
            Stage::Done => None,
            Stage::Play => Some(self.progress.state.awaiting.seat()),
            _ => Some(self.progress.stage_turn),
        }
    }

    pub fn state(&self) -> &GameState {
        &self.progress.state
    }

    pub fn entries(&self) -> &[Entry] {
        &self.entries
    }

    /// The result, once both masters have opened their secrets and decks.
    pub fn outcome(&self) -> Option<Outcome> {
        (self.progress.stage == Stage::Done)
            .then_some(self.progress.state.outcome)
            .flatten()
    }

    /// Signs `message` as the next entry. It still has to be added with [`append`](Self::append).
    pub fn sign(&self, key: &MasterKey, seat: Seat, message: Message) -> Entry {
        key.sign(seat, &self.head, message)
    }

    pub fn append(&mut self, entry: Entry) -> Result<(), Rejected> {
        if self.progress.stage == Stage::Done {
            return Err(Rejected::MatchIsOver);
        }
        if entry.previous.0 != self.head {
            return Err(Rejected::BrokenLink);
        }
        if !entry.is_signed_by(&self.setup.key_of(entry.seat)) {
            return Err(Rejected::BadSignature);
        }
        let mut progress = self.progress.clone();
        progress
            .take(
                self.rules,
                &self.setup,
                &self.beacon,
                entry.seat,
                &entry.message,
            )
            .map_err(|fault| Rejected::Fault(entry.seat, fault))?;
        self.progress = progress;
        self.head = entry.hash();
        self.entries.push(entry);
        Ok(())
    }
}

impl Progress {
    fn take(
        &mut self,
        rules: &RuleSet,
        setup: &MatchSetup,
        beacon: &[u8],
        seat: Seat,
        message: &Message,
    ) -> Result<(), Fault> {
        if let (Stage::Play, Message::Move { action, reveal }) = (self.stage, message) {
            return self.play(rules, setup, seat, action, reveal.as_ref());
        }
        if seat != self.stage_turn {
            return Err(Fault::OutOfTurn);
        }
        let own = seat as usize;
        match (self.stage, message) {
            (
                Stage::Commit,
                Message::Commit {
                    deck_list,
                    secret,
                    public_value,
                },
            ) => {
                self.commitments[own] = Commitments {
                    deck_list: deck_list.0,
                    secret: secret.0,
                    public_value: public_value.0,
                };
            }
            (Stage::RevealPublic, Message::RevealPublic { value }) => {
                if seal(&value.0) != self.commitments[own].public_value {
                    return Err(Fault::WrongOpening);
                }
                self.public_values[own] = value.0;
            }
            (Stage::DeckRoot, Message::DeckRoot { root }) => self.deck_roots[own] = root.0,
            (
                Stage::Close,
                Message::Close {
                    secret,
                    deck_list,
                    deck_salt,
                },
            ) => {
                let committed = self.commitments[own];
                if seal(&secret.0) != committed.secret
                    || deck_list_commitment(deck_list, &deck_salt.0) != committed.deck_list
                {
                    return Err(Fault::WrongOpening);
                }
                if deck_list.len() as u64 != u64::from(setup.deck_sizes[own])
                    || !rules.is_legal_deck(deck_list)
                {
                    return Err(Fault::IllegalDeck);
                }
                let opponent_public = &self.public_values[seat.other() as usize];
                let root = &self.deck_roots[own];
                if !is_honest_shuffle(root, deck_list, &secret.0, opponent_public, beacon, 0) {
                    return Err(Fault::DishonestShuffle);
                }
            }
            _ => return Err(Fault::UnexpectedMessage),
        }
        self.end_stage_turn();
        Ok(())
    }

    fn play(
        &mut self,
        rules: &RuleSet,
        setup: &MatchSetup,
        seat: Seat,
        action: &Action,
        reveal: Option<&CardReveal>,
    ) -> Result<(), Fault> {
        let own = seat as usize;
        let proven = match (card_from_hand(action), reveal) {
            (None, None) => true,
            (Some((position, card)), Some(reveal)) => {
                (reveal.position, reveal.card) == (position, card)
                    && reveal.is_under(&self.deck_roots[own], setup.deck_sizes[own])
            }
            _ => false,
        };
        if !proven {
            return Err(Fault::BadReveal);
        }
        self.state = step(rules, &self.state, seat, action).map_err(|illegal| match illegal {
            Illegal::NotYourMove => Fault::OutOfTurn,
            other => Fault::IllegalMove(other),
        })?;
        if self.state.outcome.is_some() {
            self.stage = Stage::Close;
            self.stage_turn = Seat::First;
        }
        Ok(())
    }

    fn end_stage_turn(&mut self) {
        if self.stage_turn == Seat::First {
            self.stage_turn = Seat::Second;
            return;
        }
        self.stage_turn = Seat::First;
        self.stage = match self.stage {
            Stage::Commit => Stage::RevealPublic,
            Stage::RevealPublic => Stage::DeckRoot,
            Stage::DeckRoot => Stage::Play,
            Stage::Play => Stage::Play,
            Stage::Close | Stage::Done => Stage::Done,
        };
    }
}

fn card_from_hand(action: &Action) -> Option<(u32, crate::card::CardId)> {
    match *action {
        Action::PlayWellspring { position, card }
        | Action::Invoke { position, card, .. }
        | Action::Discard { position, card } => Some((position, card)),
        _ => None,
    }
}

/// What a referee concludes from the entries a master hands in.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Judgement {
    Finished(Outcome),
    /// The entry at `entry` is signed by `seat` and breaks the rules.
    Cheated {
        seat: Seat,
        fault: Fault,
        entry: usize,
    },
    /// The entries are fine and stop here. If the awaited master sends nothing in time, that
    /// master loses.
    Waiting(Seat),
}

/// The entry at this index is not signed by its seat or does not follow the entry before it, so
/// the entries prove nothing about either master.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct NotEvidence {
    pub entry: usize,
}

pub fn judge(
    rules: &RuleSet,
    setup: &MatchSetup,
    beacon: &[u8],
    entries: &[Entry],
) -> Result<Judgement, NotEvidence> {
    let mut log = MatchLog::new(rules, setup.clone(), beacon);
    for (index, entry) in entries.iter().enumerate() {
        match log.append(entry.clone()) {
            Ok(()) => {}
            Err(Rejected::Fault(seat, fault)) => {
                return Ok(Judgement::Cheated {
                    seat,
                    fault,
                    entry: index,
                });
            }
            Err(_) => return Err(NotEvidence { entry: index }),
        }
    }
    Ok(match (log.outcome(), log.awaited()) {
        (Some(outcome), _) => Judgement::Finished(outcome),
        (None, Some(seat)) => Judgement::Waiting(seat),
        (None, None) => unreachable!("a match that awaits nobody is done and has an outcome"),
    })
}
