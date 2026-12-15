//! Two bot masters with their keys, and the signed log they share.

use super::bot::{BEACON, Master, SEASON_DECK, fire_against_earth};
use bestiarium::commit::{deck_list_commitment, seal};
use bestiarium::rules::RuleSet;
use bestiarium::state::Seat;
use bestiarium::transcript::{
    Bytes, Entry, Expected, Fault, Judgement, MasterKey, MatchLog, MatchSetup, Message,
    NotEvidence, Rejected, judge,
};

pub const DECK_SALT: [u8; 32] = [42; 32];
/// Entries of the three opening stages, two per stage.
pub const OPENING: usize = 6;

/// Both masters of a match with their keys, and the log they share.
pub struct Duel<'a> {
    pub rules: &'a RuleSet,
    pub setup: MatchSetup,
    pub masters: [Master; 2],
    pub log: MatchLog<'a>,
}

pub fn key(seat: Seat) -> MasterKey {
    MasterKey::from_seed(&[seat as u8 + 21; 32])
}

impl<'a> Duel<'a> {
    pub fn new(rules: &'a RuleSet) -> Self {
        let masters = fire_against_earth(rules);
        let setup = MatchSetup {
            rules_hash: Bytes(rules.hash()),
            first_key: key(Seat::First).public(),
            second_key: key(Seat::Second).public(),
            deck_sizes: masters
                .each_ref()
                .map(|master| master.deck_list.len() as u32),
            starts: Seat::First,
            beacon_round: 1,
        };
        let log = MatchLog::new(rules, setup.clone(), BEACON);
        Duel {
            rules,
            setup,
            masters,
            log,
        }
    }

    /// The second master plays a deck that shuffles its grave back in.
    pub fn with_reshuffles(rules: &'a RuleSet) -> Self {
        let mut duel = Duel::new(rules);
        duel.masters[1] = Master::new(rules, Seat::Second, "Old Grove", SEASON_DECK);
        duel
    }

    pub fn master(&self, seat: Seat) -> &Master {
        &self.masters[seat as usize]
    }

    pub fn send(&mut self, seat: Seat, message: Message) -> Result<(), Rejected> {
        let entry = self.log.sign(&key(seat), seat, message);
        self.log.append(entry)
    }

    pub fn commit_message(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        Message::Commit {
            deck_list: Bytes(deck_list_commitment(&master.deck_list, &DECK_SALT)),
            secret: Bytes(seal(&master.secret)),
            public_value: Bytes(seal(&master.public)),
            chain_end: Bytes(master.chain.end()),
        }
    }

    pub fn close_message(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        Message::Close {
            secret: Bytes(master.secret),
            deck_list: master.deck_list.clone(),
            deck_salt: Bytes(DECK_SALT),
        }
    }

    pub fn open(&mut self) {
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

    /// The bot's next move, without the chain link it may carry.
    pub fn bot_move(&self, seat: Seat) -> Message {
        let master = self.master(seat);
        let action = master.choose(self.rules, self.log.state());
        let own_state = self.log.state().master(seat);
        let reveal = action
            .shown_card()
            .map(|(draw_number, _)| master.deck.reveal(own_state, draw_number).unwrap());
        Message::Move {
            action,
            reveal,
            link: None,
        }
    }

    /// The honest message the awaited master owes at any stage of the match.
    pub fn next_message(&mut self, seat: Seat) -> Message {
        match self.log.expected().unwrap() {
            Expected::Move => {
                let mut message = self.bot_move(seat);
                if let Message::Move { action, link, .. } = &mut message
                    && self.log.link_follows(seat, action)
                {
                    *link = Some(Bytes(
                        self.masters[seat as usize].chain.reveal_next().unwrap(),
                    ));
                }
                message
            }
            Expected::ChainLink => {
                let link = self.masters[seat as usize].chain.reveal_next().unwrap();
                Message::ChainLink { value: Bytes(link) }
            }
            Expected::DeckRoot => {
                let own_state = self.log.state().master(seat).clone();
                let reshuffled = self.log.owes_deck_root().is_some();
                let master = &mut self.masters[seat as usize];
                if reshuffled {
                    master.deck.reshuffle(&own_state, &master.opponent_public);
                }
                Message::DeckRoot {
                    root: Bytes(master.deck.root()),
                }
            }
            Expected::Commit => self.commit_message(seat),
            Expected::RevealPublic => Message::RevealPublic {
                value: Bytes(self.master(seat).public),
            },
            Expected::Close => self.close_message(seat),
        }
    }

    pub fn play_out(&mut self) {
        while self.log.state().outcome.is_none() {
            self.send_next();
        }
    }

    pub fn send_next(&mut self) {
        let seat = self.log.awaited().unwrap();
        let message = self.next_message(seat);
        self.send(seat, message).unwrap();
    }

    pub fn play_until(&mut self, expected: Expected) {
        while self.log.expected() != Some(expected) {
            assert!(
                self.log.state().outcome.is_none(),
                "the match ended before {expected:?}"
            );
            self.send_next();
        }
    }

    /// Plays until the owner of a reshuffled deck owes the root of its new order.
    pub fn play_until_reshuffle(&mut self) {
        while self.log.owes_deck_root().is_none() {
            assert!(
                self.log.state().outcome.is_none(),
                "the match ended before a reshuffle"
            );
            self.send_next();
        }
    }

    pub fn close(&mut self) {
        for seat in [Seat::First, Seat::Second] {
            self.send(seat, self.close_message(seat)).unwrap();
        }
    }

    pub fn judge(&self, entries: &[Entry]) -> Result<Judgement, NotEvidence> {
        judge(self.rules, &self.setup, BEACON, entries)
    }

    /// The judgement after `seat` signs `message` on top of the log as it is.
    pub fn judge_with(&self, seat: Seat, message: Message) -> Result<Judgement, NotEvidence> {
        let mut entries = self.log.entries().to_vec();
        entries.push(self.log.sign(&key(seat), seat, message));
        self.judge(&entries)
    }

    pub fn cheated(&self, seat: Seat, fault: Fault) -> Result<Judgement, NotEvidence> {
        Ok(Judgement::Cheated {
            seat,
            fault,
            entry: self.log.entries().len(),
        })
    }
}
