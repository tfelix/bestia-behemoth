use super::Bytes;
use super::entry::{Entry, MasterKey, MatchSetup, Message};
use super::private_deck::contents_after_reshuffle;
use crate::action::{Action, Illegal};
use crate::card::CardId;
use crate::commit::{
    CardReveal, Digest, ShuffledDeck, deck_list_commitment, is_next_chain_link, seal,
};
use crate::kernel::{start, step};
use crate::rules::RuleSet;
use crate::state::{Awaiting, GameState, Outcome, Seat};
use serde::{Deserialize, Serialize};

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

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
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
    /// Two different entries after the same entry. Only who has both can see it, so `judge`
    /// never reports it: the referee does.
    TwoEntries,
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

/// The kind of message the awaited master must send.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Expected {
    Commit,
    RevealPublic,
    DeckRoot,
    Move,
    ChainLink,
    Close,
}

#[derive(Clone, Copy, Default)]
struct Commitments {
    deck_list: Digest,
    secret: Digest,
    public_value: Digest,
}

/// One committed deck order of a master.
#[derive(Clone, Copy)]
struct DeckOrder {
    root: Digest,
    size: u32,
}

/// Everything the entries so far have established. A new entry is checked on a copy.
#[derive(Clone)]
struct Progress {
    stage: Stage,
    /// Who sends next in a stage where the first seat goes before the second.
    stage_turn: Seat,
    commitments: [Commitments; 2],
    public_values: [Digest; 2],
    /// The deck orders each master committed to, the one from before the play first.
    deck_orders: [Vec<DeckOrder>; 2],
    /// The newest known link of each master's hash chain.
    chain_links: [Digest; 2],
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
            deck_orders: [Vec::new(), Vec::new()],
            chain_links: [[0; 32]; 2],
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
        self.progress.awaited().map(|(seat, _)| seat)
    }

    pub fn expected(&self) -> Option<Expected> {
        self.progress.awaited().map(|(_, expected)| expected)
    }

    pub fn state(&self) -> &GameState {
        &self.progress.state
    }

    pub fn entries(&self) -> &[Entry] {
        &self.entries
    }

    /// The master who still has to commit to the deck order after a reshuffle. A chain link
    /// awaited while one is owed is for that reshuffle, not for a pick.
    pub fn owes_deck_root(&self) -> Option<Seat> {
        (self.progress.stage == Stage::Play)
            .then(|| self.progress.owes_deck_root())
            .flatten()
    }

    /// Whether `action` by `seat` makes the opponent wait for the mover's chain link. The move
    /// may then carry the link.
    pub fn link_follows(&self, seat: Seat, action: &Action) -> bool {
        let Ok(next) = step(self.rules, &self.progress.state, seat, action) else {
            return false;
        };
        let mut progress = self.progress.clone();
        progress.state = next;
        progress.awaited() == Some((seat, Expected::ChainLink))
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

    pub(super) fn is_signed_by_its_seat(&self, entry: &Entry) -> bool {
        entry.is_signed_by(&self.setup.key_of(entry.seat))
    }

    pub fn append(&mut self, entry: Entry) -> Result<(), Rejected> {
        self.check_place(&entry)?;
        if !self.is_signed_by_its_seat(&entry) {
            return Err(Rejected::BadSignature);
        }
        self.take(entry)
    }

    /// For an entry this process has just made with [`sign`](Self::sign). Everything but the
    /// signature is checked: that check costs more than all the others together.
    pub(crate) fn append_own(&mut self, entry: Entry) -> Result<(), Rejected> {
        self.check_place(&entry)?;
        debug_assert!(self.is_signed_by_its_seat(&entry));
        self.take(entry)
    }

    fn check_place(&self, entry: &Entry) -> Result<(), Rejected> {
        if self.progress.stage == Stage::Done {
            return Err(Rejected::MatchIsOver);
        }
        if entry.previous.0 != self.head {
            return Err(Rejected::BrokenLink);
        }
        Ok(())
    }

    fn take(&mut self, entry: Entry) -> Result<(), Rejected> {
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
    fn awaited(&self) -> Option<(Seat, Expected)> {
        let in_stage = |expected| Some((self.stage_turn, expected));
        match self.stage {
            Stage::Commit => in_stage(Expected::Commit),
            Stage::RevealPublic => in_stage(Expected::RevealPublic),
            Stage::DeckRoot => in_stage(Expected::DeckRoot),
            Stage::Close => in_stage(Expected::Close),
            Stage::Done => None,
            // A pick waits for the new deck order, so the order is fixed before its link.
            Stage::Play => Some(match (self.owes_deck_root(), self.state.awaiting) {
                (Some(owner), _) => (owner, Expected::DeckRoot),
                (None, Awaiting::Pick(giver)) => (giver, Expected::ChainLink),
                (None, awaiting) => (awaiting.seat(), Expected::Move),
            }),
        }
    }

    /// The master whose deck was reshuffled by the kernel and has no committed order yet.
    fn owes_deck_root(&self) -> Option<Seat> {
        [Seat::First, Seat::Second].into_iter().find(|&seat| {
            self.state.master(seat).reshuffles.len() >= self.deck_orders[seat as usize].len()
        })
    }

    fn take(
        &mut self,
        rules: &RuleSet,
        setup: &MatchSetup,
        beacon: &[u8],
        seat: Seat,
        message: &Message,
    ) -> Result<(), Fault> {
        let own = seat as usize;
        let (awaited, expected) = self.awaited().ok_or(Fault::UnexpectedMessage)?;
        let concedes = matches!(
            message,
            Message::Move {
                action: Action::Concede,
                ..
            }
        );
        if seat != awaited && !(self.stage == Stage::Play && concedes) {
            return Err(Fault::OutOfTurn);
        }
        match (expected, message) {
            (
                _,
                Message::Move {
                    action,
                    reveal,
                    link,
                },
            ) if self.stage == Stage::Play => {
                if expected != Expected::Move && !concedes {
                    return Err(Fault::UnexpectedMessage);
                }
                self.play(rules, seat, action, reveal.as_ref())?;
                return match link {
                    None => Ok(()),
                    // The opponent acted before this move, so the link comes too late to help
                    // the opponent, just as a `ChainLink` after it would.
                    Some(value) if self.awaited() == Some((seat, Expected::ChainLink)) => {
                        self.give_link(rules, seat, value)
                    }
                    Some(_) => Err(Fault::UnexpectedMessage),
                };
            }
            (
                Expected::Commit,
                Message::Commit {
                    deck_list,
                    secret,
                    public_value,
                    chain_end,
                },
            ) => {
                self.commitments[own] = Commitments {
                    deck_list: deck_list.0,
                    secret: secret.0,
                    public_value: public_value.0,
                };
                self.chain_links[own] = chain_end.0;
            }
            (Expected::RevealPublic, Message::RevealPublic { value }) => {
                if seal(&value.0) != self.commitments[own].public_value {
                    return Err(Fault::WrongOpening);
                }
                self.public_values[own] = value.0;
            }
            (Expected::ChainLink, Message::ChainLink { value }) => {
                return self.give_link(rules, seat, value);
            }
            (Expected::DeckRoot, Message::DeckRoot { root }) => {
                let order = DeckOrder {
                    root: root.0,
                    size: self.size_of_next_order(setup, seat),
                };
                self.deck_orders[own].push(order);
                if self.stage == Stage::Play {
                    return Ok(());
                }
            }
            (
                Expected::Close,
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
                if !self.orders_are_honest_shuffles(seat, deck_list, &secret.0, beacon) {
                    return Err(Fault::DishonestShuffle);
                }
            }
            _ => return Err(Fault::UnexpectedMessage),
        }
        self.end_stage_turn();
        Ok(())
    }

    /// The deck before the play has the size from the setup. A reshuffled deck has what was left
    /// of the order before it, and the cards that came back from the grave.
    fn size_of_next_order(&self, setup: &MatchSetup, seat: Seat) -> u32 {
        let master = self.state.master(seat);
        let number = self.deck_orders[seat as usize].len();
        let Some(order_before) = self.deck_orders[seat as usize].last() else {
            return setup.deck_sizes[seat as usize];
        };
        let returned = master.reshuffles[number - 1].returned.len() as u32;
        order_before.size - master.missing_after_reshuffle(number) + returned
    }

    /// Rebuilds every deck order of `seat` from the opened secret and compares the roots.
    fn orders_are_honest_shuffles(
        &self,
        seat: Seat,
        deck_list: &[CardId],
        secret: &Digest,
        beacon: &[u8],
    ) -> bool {
        let master = self.state.master(seat);
        let opponent_public = &self.public_values[seat.other() as usize];
        let mut contents = deck_list.to_vec();
        for (number, committed) in self.deck_orders[seat as usize].iter().enumerate() {
            if number > 0 {
                contents = contents_after_reshuffle(master, number, &contents);
            }
            let rebuilt =
                ShuffledDeck::shuffle(&contents, secret, opponent_public, beacon, number as u32);
            if rebuilt.root() != committed.root {
                return false;
            }
            contents = rebuilt.order().to_vec();
        }
        true
    }

    fn give_link(&mut self, rules: &RuleSet, seat: Seat, value: &Bytes<32>) -> Result<(), Fault> {
        let own = seat as usize;
        if !is_next_chain_link(&value.0, &self.chain_links[own]) {
            return Err(Fault::WrongOpening);
        }
        self.chain_links[own] = value.0;
        let pick = Action::Pick { value: *value };
        self.play(rules, seat, &pick, None)
    }

    fn play(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        action: &Action,
        reveal: Option<&CardReveal>,
    ) -> Result<(), Fault> {
        let proven = match (action.shown_card(), reveal) {
            (None, None) => true,
            (Some((draw_number, card)), Some(reveal)) => {
                let place = self.state.master(seat).deck_place(draw_number);
                let order = place.and_then(|place| {
                    let order = self.deck_orders[seat as usize].get(place.shuffle as usize)?;
                    Some((place, order))
                });
                order.is_some_and(|(place, order)| {
                    (reveal.position, reveal.card) == (place.position, card)
                        && reveal.is_under(&order.root, order.size)
                })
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
