//! A match dealt by one host that both masters trust, such as the game server. The host holds the
//! secrets and decks of both masters and signs for both. Every message still goes through the
//! signed log and a [`Referee`], so the match keeps its evidence and its chess clock.

use crate::action::{Action, Illegal};
use crate::bot;
use crate::card::{CardId, CardKind};
use crate::commit::{Digest, HashChain, commitment, deck_list_commitment, seal};
use crate::element::Element;
use crate::kernel::step;
use crate::options::{Options, options};
use crate::rules::RuleSet;
use crate::state::{Awaiting, FieldId, GameState, Seat, SpellId};
use crate::transcript::{
    Bytes, ClockRules, Entry, Expected, MasterKey, MatchLog, MatchSetup, Message, PrivateDeck,
    Referee, Verdict,
};
use serde::Serialize;
use std::collections::BTreeMap;

const SEATS: [Seat; 2] = [Seat::First, Seat::Second];
/// More random values than a match needs: one for each pick.
const CHAIN_LENGTH: u32 = 1024;

struct Side {
    key: MasterKey,
    secret: Digest,
    public: Digest,
    deck_salt: Digest,
    deck_list: Vec<CardId>,
    deck: PrivateDeck,
    /// Random values for the opponent's picks.
    chain: HashChain,
}

pub struct Table<'r> {
    rules: &'r RuleSet,
    /// Keeps the one log of the match. The table reads the match from it, see [`Table::log`].
    referee: Referee<'r>,
    /// The time of the request that is being answered.
    now_ms: u64,
    sides: [Side; 2],
    /// Every card that was ever on the field or on the chain, so a move that names one can
    /// still be read after the card is gone.
    field_cards: BTreeMap<FieldId, CardId>,
    spell_cards: BTreeMap<SpellId, CardId>,
    /// How many entries of the log each master has already seen in a view.
    seen: [usize; 2],
}

/// What one master may see of the match: the public state, the own hand and the own deck top
/// while arranging it. It holds no card of the opponent that was not shown.
#[derive(Debug, Serialize)]
pub struct SeatView {
    pub seat: Seat,
    pub state: GameState,
    pub hand: Vec<HandCard>,
    /// The top cards of the own deck while the master may put them in an order.
    pub arrange: Vec<CardId>,
    /// What the master may do now, found by trying each candidate on the kernel.
    pub options: Options,
    /// Attack and health left of each Bestia on the field.
    pub numbers: BTreeMap<u32, (i32, i32)>,
    /// The moves of both masters since the last view of this master, oldest first.
    pub moves: Vec<SeenMove>,
    pub clock: Clock,
    pub verdict: Verdict,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
pub struct HandCard {
    pub position: u32,
    pub card: CardId,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct SeenMove {
    pub seat: Seat,
    pub action: Action,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
pub struct Clock {
    pub first_ms: u64,
    pub second_ms: u64,
    /// The master whose time runs, while the match runs.
    pub running: Option<Seat>,
}

/// Why the table did not take an action.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Refusal {
    MatchIsOver,
    NotYourMove,
    Illegal(Illegal),
}

impl<'r> Table<'r> {
    /// All secrets, and the beacon too, follow from `seed`. The host takes it from a secure
    /// random source: whoever knows the seed knows the order of both decks.
    pub fn open(
        rules: &'r RuleSet,
        decks: [Vec<CardId>; 2],
        seed: &[u8],
        clock: ClockRules,
        now_ms: u64,
    ) -> Table<'r> {
        let root_secret = commitment(seed, &[0; 32]);
        let derive = |label: &str| commitment(label.as_bytes(), &root_secret);
        let beacon = derive("beacon");

        let publics = [derive("public/first"), derive("public/second")];
        let [first_deck, second_deck] = decks;
        let mut deck_lists = [Some(first_deck), Some(second_deck)];
        let sides = SEATS.map(|seat| {
            let own = seat as usize;
            let secret = derive(&format!("secret/{own}"));
            let deck_list = deck_lists[own]
                .take()
                .expect("each seat takes its own deck");
            let opponent_public = &publics[seat.other() as usize];
            Side {
                key: MasterKey::from_seed(&derive(&format!("key/{own}"))),
                secret,
                public: publics[own],
                deck_salt: derive(&format!("deck-salt/{own}")),
                deck: PrivateDeck::new(&deck_list, &secret, opponent_public, &beacon),
                chain: HashChain::new(derive(&format!("chain/{own}")), CHAIN_LENGTH),
                deck_list,
            }
        });
        let setup = MatchSetup {
            rules_hash: Bytes(rules.hash()),
            first_key: sides[0].key.public(),
            second_key: sides[1].key.public(),
            deck_sizes: [
                sides[0].deck_list.len() as u32,
                sides[1].deck_list.len() as u32,
            ],
            starts: if beacon[0] % 2 == 0 {
                Seat::First
            } else {
                Seat::Second
            },
            beacon_round: 0,
        };
        let mut table = Table {
            rules,
            referee: Referee::new(rules, setup, &beacon, clock, now_ms),
            now_ms,
            sides,
            field_cards: BTreeMap::new(),
            spell_cards: BTreeMap::new(),
            seen: [0; 2],
        };
        table.open_log();
        table.play_forced_moves();
        table
    }

    fn open_log(&mut self) {
        for seat in SEATS {
            let side = &self.sides[seat as usize];
            let commit = Message::Commit {
                deck_list: Bytes(deck_list_commitment(&side.deck_list, &side.deck_salt)),
                secret: Bytes(seal(&side.secret)),
                public_value: Bytes(seal(&side.public)),
                chain_end: Bytes(side.chain.end()),
            };
            self.send(seat, commit);
        }
        for seat in SEATS {
            let value = Bytes(self.sides[seat as usize].public);
            self.send(seat, Message::RevealPublic { value });
        }
        for seat in SEATS {
            let root = Bytes(self.sides[seat as usize].deck.root());
            self.send(seat, Message::DeckRoot { root });
        }
    }

    /// Takes `action` of `seat` at `now_ms`. A card from the hand is named by its draw number
    /// only: the table puts in the face it dealt. Either master may concede at any time.
    pub fn act(&mut self, seat: Seat, action: Action, now_ms: u64) -> Result<(), Refusal> {
        self.now_ms = now_ms;
        if self.verdict().outcome().is_some() {
            return Err(Refusal::MatchIsOver);
        }
        let concedes = action == Action::Concede;
        if !concedes && (self.log().awaited() != Some(seat) || self.state().outcome.is_some()) {
            return Err(Refusal::NotYourMove);
        }
        let action = self.with_dealt_face(seat, action)?;
        self.play(seat, action).map_err(Refusal::Illegal)?;
        self.play_forced_moves();
        Ok(())
    }

    /// What `seat` may see now. The moves are those since the last view of `seat`.
    pub fn view(&mut self, seat: Seat) -> SeatView {
        let verdict = self.verdict();
        let running = match verdict {
            Verdict::Running { awaited, .. } => Some(awaited),
            _ => None,
        };
        let hand = self.hand(seat);
        let new_entries = &self.log().entries()[self.seen[seat as usize]..];
        let moves = new_entries
            .iter()
            .filter_map(|entry| match &entry.message {
                Message::Move { action, .. } => Some(SeenMove {
                    seat: entry.seat,
                    action: action.clone(),
                }),
                _ => None,
            })
            .collect();
        self.seen[seat as usize] = self.log().entries().len();
        SeatView {
            seat,
            state: self.state().clone(),
            options: options(self.rules, self.state(), seat, &hand),
            hand: hand
                .into_iter()
                .map(|(position, card)| HandCard { position, card })
                .collect(),
            arrange: self.cards_to_arrange(seat),
            numbers: self.bestia_numbers(),
            moves,
            clock: Clock {
                first_ms: self.time_left_ms(Seat::First),
                second_ms: self.time_left_ms(Seat::Second),
                running,
            },
            verdict,
        }
    }

    /// The referee's word on the match at the time of the last request.
    pub fn verdict(&mut self) -> Verdict {
        self.referee.verdict(self.now_ms)
    }

    /// Moves the time forward, for example to find out whether a master ran out of time.
    pub fn tick(&mut self, now_ms: u64) -> Verdict {
        self.now_ms = now_ms;
        self.verdict()
    }

    pub fn time_left_ms(&self, seat: Seat) -> u64 {
        self.referee.time_left_ms(seat, self.now_ms)
    }

    fn log(&self) -> &MatchLog<'r> {
        self.referee.log()
    }

    pub fn state(&self) -> &GameState {
        self.log().state()
    }

    pub fn awaited(&self) -> Option<Seat> {
        self.log().awaited()
    }

    pub fn rules(&self) -> &'r RuleSet {
        self.rules
    }

    /// The signed entries: the evidence of the match.
    pub fn entries(&self) -> &[Entry] {
        self.log().entries()
    }

    /// The cards `seat` holds, each with its draw number.
    pub fn hand(&self, seat: Seat) -> Vec<(u32, CardId)> {
        self.sides[seat as usize]
            .deck
            .hand(self.state().master(seat))
    }

    /// The top cards of the deck of `seat` while that master may put them in an order.
    pub fn cards_to_arrange(&self, seat: Seat) -> Vec<CardId> {
        let master = self.state().master(seat);
        let deck = &self.sides[seat as usize].deck;
        let looked_at = master.cards_to_arrange().into_iter();
        looked_at
            .filter_map(|place| deck.card_at_place(master, place))
            .collect()
    }

    /// Attack and health left of each Bestia on the field, as the engine counts them.
    pub fn bestia_numbers(&self) -> BTreeMap<u32, (i32, i32)> {
        let numbers_of = |id: &FieldId| Some((id.0, self.state().bestia_numbers(self.rules, *id)?));
        self.state().field.keys().filter_map(numbers_of).collect()
    }

    /// The card that is or was on the field under `id`.
    pub fn field_card(&self, id: FieldId) -> Option<CardId> {
        self.field_cards.get(&id).copied()
    }

    /// The card that is or was on the chain under `id`.
    pub fn spell_card(&self, id: SpellId) -> Option<CardId> {
        self.spell_cards.get(&id).copied()
    }

    /// What the simple opponent would do in the place of `seat`.
    pub fn bot_action(&self, seat: Seat) -> Action {
        let own_state = self.state().master(seat);
        let deck = &self.sides[seat as usize].deck;
        let card_drawn_as = |draw_number| {
            let card = deck.drawn_card(own_state, draw_number);
            card.expect("a drawn card has a place in the deck")
        };
        bot::choose(
            self.rules,
            self.state(),
            seat,
            &self.hand(seat),
            &card_drawn_as,
        )
    }

    /// The action with the face of the card the table dealt at its draw number, so a master can
    /// neither name a card it does not hold nor see one it did not draw.
    fn with_dealt_face(&self, seat: Seat, action: Action) -> Result<Action, Refusal> {
        let Some((position, _)) = action.shown_card() else {
            return Ok(action);
        };
        let master = self.state().master(seat);
        let may_show = match action {
            Action::Mill { .. } => master.to_mill.contains(&position),
            _ => master.hand().any(|draw_number| draw_number == position),
        };
        let face = may_show
            .then(|| self.sides[seat as usize].deck.drawn_card(master, position))
            .flatten()
            .ok_or(Refusal::Illegal(Illegal::NotInHand))?;
        Ok(match action {
            Action::PlayWellspring { position, .. } => Action::PlayWellspring {
                position,
                card: face,
            },
            Action::Invoke {
                position,
                target,
                x,
                ..
            } => Action::Invoke {
                position,
                card: face,
                target,
                x,
            },
            Action::Discard { position, .. } => Action::Discard {
                position,
                card: face,
            },
            Action::Mill { position, .. } => Action::Mill {
                position,
                card: face,
            },
            other => other,
        })
    }

    /// A master who must show a milled card has no choice, so the table does it. Once the match
    /// is decided, both masters open their secrets: only then the referee calls it finished.
    fn play_forced_moves(&mut self) {
        while self.state().outcome.is_none() {
            let Some(seat) = self.log().awaited() else {
                break;
            };
            if self.log().expected() != Some(Expected::Move)
                || self.state().awaiting != Awaiting::Mill(seat)
            {
                break;
            }
            let action = self.bot_action(seat);
            self.play(seat, action)
                .expect("the face of a milled card is the dealt one");
        }
        if self.log().expected() == Some(Expected::Close) {
            self.close();
        }
    }

    fn close(&mut self) {
        for seat in SEATS {
            let side = &self.sides[seat as usize];
            let close = Message::Close {
                secret: Bytes(side.secret),
                deck_list: side.deck_list.clone(),
                deck_salt: Bytes(side.deck_salt),
            };
            self.send(seat, close);
        }
    }

    /// Takes `action` for `seat`. An invoke or an ability first channels wellsprings until it
    /// is paid.
    fn play(&mut self, seat: Seat, action: Action) -> Result<(), Illegal> {
        while step(self.rules, self.state(), seat, &action) == Err(Illegal::CannotPay) {
            let Some(source) = self.wellspring_to_pay(seat, &action) else {
                break;
            };
            self.send(
                seat,
                Message::Move {
                    action: Action::Channel { source },
                    reveal: None,
                    link: None,
                },
            );
        }
        step(self.rules, self.state(), seat, &action)?;
        let deck = &self.sides[seat as usize].deck;
        let shown = action.shown_card();
        let reveal =
            shown.and_then(|(position, _)| deck.reveal(self.state().master(seat), position));
        let link = self
            .log()
            .link_follows(seat, &action)
            .then(|| self.next_link(seat));
        self.send(
            seat,
            Message::Move {
                action,
                reveal,
                link,
            },
        );
        self.give_random_values();
        Ok(())
    }

    /// After a reshuffle the owner commits to the new deck order. After a move that takes
    /// cards from the middle of a deck, the opponent gives a fresh random value. The table
    /// holds both sides, so it happens at once.
    fn give_random_values(&mut self) {
        while let Some(seat) = self.log().awaited() {
            match self.log().expected() {
                Some(Expected::DeckRoot) => {
                    let own_state = self.state().master(seat).clone();
                    let opponent_public = self.sides[seat.other() as usize].public;
                    let deck = &mut self.sides[seat as usize].deck;
                    deck.reshuffle(&own_state, &opponent_public);
                    let root = Bytes(deck.root());
                    self.send(seat, Message::DeckRoot { root });
                }
                Some(Expected::ChainLink) => {
                    let value = self.next_link(seat);
                    self.send(seat, Message::ChainLink { value });
                }
                _ => break,
            }
        }
    }

    /// A ready wellspring of `seat`, one of the card's own elements before any other.
    fn wellspring_to_pay(&self, seat: Seat, action: &Action) -> Option<FieldId> {
        let rules = self.rules;
        let cost = match action {
            Action::Invoke { card, x, .. } => {
                let mut cost = rules.card(*card)?.cost.clone();
                cost.add(Element::Normal, *x);
                cost
            }
            Action::Activate {
                source, ability, ..
            } => {
                let card = rules.card(self.state().field.get(source)?.card)?;
                card.abilities().get(*ability as usize)?.cost.clone()
            }
            Action::PayUpkeep => {
                let asking = self.state().field.get(self.state().upkeep_due.first()?)?;
                rules.card(asking.card)?.upkeep.as_ref()?.cost.clone()
            }
            _ => return None,
        };
        let ready = self.state().field.iter().filter_map(|(&id, on_field)| {
            match rules.card(on_field.card)?.kind {
                CardKind::Wellspring { element }
                    if on_field.master == seat && !on_field.exhausted =>
                {
                    Some((id, element))
                }
                _ => None,
            }
        });
        ready
            .max_by_key(|&(id, element)| (cost.amount(element) > 0, std::cmp::Reverse(id)))
            .map(|(id, _)| id)
    }

    fn next_link(&mut self, seat: Seat) -> Bytes<32> {
        let link = self.sides[seat as usize].chain.reveal_next();
        Bytes(link.expect("the chain is longer than a match"))
    }

    fn send(&mut self, seat: Seat, message: Message) {
        let key = &self.sides[seat as usize].key;
        let entry = self.log().sign(key, seat, message);
        let verdict = self
            .referee
            .receive_own(entry, self.now_ms)
            .expect("the referee is asked for the time before a master sends");
        assert!(
            !matches!(verdict, Verdict::Cheated { .. }),
            "the table only sends messages it has checked: {verdict:?}"
        );
        let state = self.referee.log().state();
        let on_field = state.field.iter().map(|(&id, card)| (id, card.card));
        self.field_cards.extend(on_field);
        let on_chain = state.chain.iter().map(|spell| (spell.id, spell.card));
        self.spell_cards.extend(on_chain);
    }
}
