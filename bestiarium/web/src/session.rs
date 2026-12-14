//! One match of the human master against the simple opponent. Both sides live in this module,
//! and still every message goes through the signed log, as it would between two machines.

use bestiarium::action::{Action, Illegal};
use bestiarium::bot;
use bestiarium::card::{CardDef, CardId, CardKind};
use bestiarium::commit::{Digest, HashChain, commitment, deck_list_commitment, seal};
use bestiarium::element::Element;
use bestiarium::kernel::step;
use bestiarium::options::options;
use bestiarium::rules::RuleSet;
use bestiarium::state::{Awaiting, GameState, Seat, Target};
use bestiarium::text::rules_text;
use bestiarium::transcript::{
    Bytes, ClockRules, Expected, MasterKey, MatchLog, MatchSetup, Message, PrivateDeck, Referee,
    Verdict,
};
use serde_json::{Value, json};
use std::collections::BTreeMap;
use std::sync::OnceLock;

const RULES_JSON: &[u8] = include_bytes!("../../rules/first-hunt.json");
const HUMAN: Seat = Seat::First;
const BOT: Seat = Seat::Second;
const SEATS: [Seat; 2] = [Seat::First, Seat::Second];
const DEAREST_CARD_OF_ELEMENT: u32 = 4;
const DEAREST_CARD_OF_NO_ELEMENT: u32 = 1;
/// More reshuffles than a demo match has.
const CHAIN_LENGTH: u32 = 256;
const CLOCK: ClockRules = ClockRules {
    bank_ms: 120_000,
    increment_ms: 10_000,
};

fn rules() -> &'static RuleSet {
    static RULES: OnceLock<RuleSet> = OnceLock::new();
    RULES.get_or_init(|| RuleSet::from_json(RULES_JSON).expect("the built-in rules are valid"))
}

pub fn rules_json() -> Value {
    let cards: Value = serde_json::from_slice(RULES_JSON).expect("the built-in rules are JSON");
    let texts: BTreeMap<u32, String> = rules()
        .cards()
        .map(|card| (card.id.0, rules_text(card)))
        .collect();
    json!({ "hash": Bytes(rules().hash()), "rules": cards, "texts": texts })
}

struct Side {
    key: MasterKey,
    secret: Digest,
    public: Digest,
    deck_salt: Digest,
    deck_list: Vec<CardId>,
    deck: PrivateDeck,
    /// Random values for the opponent's reshuffles.
    chain: HashChain,
}

pub struct Session {
    log: MatchLog<'static>,
    /// Gets every entry, as the game server would between two machines.
    referee: Referee<'static>,
    /// The time of the request that is being answered.
    now_ms: u64,
    sides: [Side; 2],
    /// What happened since the page last got a view.
    events: Vec<Value>,
}

impl Session {
    /// All secrets follow from `seed`, which the page takes from the browser's random source.
    /// The beacon does too: a real match waits for a public beacon round instead.
    pub fn new(seed: &str, deck_elements: [Element; 2], now_ms: u64) -> Session {
        let root_secret = commitment(seed.as_bytes(), &[0; 32]);
        let derive = |label: &str| commitment(label.as_bytes(), &root_secret);
        let beacon = derive("beacon");

        let publics = [derive("public/first"), derive("public/second")];
        let sides = SEATS.map(|seat| {
            let own = seat as usize;
            let secret = derive(&format!("secret/{own}"));
            let deck_list = mono_deck(deck_elements[own]);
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
            rules_hash: Bytes(rules().hash()),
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
        let mut session = Session {
            log: MatchLog::new(rules(), setup.clone(), &beacon),
            referee: Referee::new(rules(), setup, &beacon, CLOCK, now_ms),
            now_ms,
            sides,
            events: Vec::new(),
        };
        session.open();
        session.let_the_bot_play();
        session
    }

    fn open(&mut self) {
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

    pub fn act(&mut self, action: Action, now_ms: u64) -> Value {
        self.now_ms = now_ms;
        if self.verdict().outcome().is_some() {
            return self.view();
        }
        if self.log.awaited() != Some(HUMAN) || self.state().outcome.is_some() {
            return json!({ "error": "it is not your move" });
        }
        if let Err(illegal) = self.play(HUMAN, action) {
            return json!({ "error": format!("{illegal:?}") });
        }
        self.let_the_bot_play();
        self.view()
    }

    pub fn tick(&mut self, now_ms: u64) -> Value {
        self.now_ms = now_ms;
        self.view()
    }

    fn verdict(&mut self) -> Verdict {
        self.referee.verdict(self.now_ms)
    }

    pub fn view(&mut self) -> Value {
        let hand = self.hand(HUMAN);
        let verdict = self.verdict();
        let running = match verdict {
            Verdict::Running { awaited, .. } => Some(awaited),
            _ => None,
        };
        json!({
            "state": self.state(),
            "hand": hand.iter().map(|&(position, card)| json!({ "position": position, "card": card })).collect::<Vec<_>>(),
            "options": options(rules(), self.state(), HUMAN, &hand),
            "human": HUMAN,
            "numbers": self.bestia_numbers(),
            "arrange": self.cards_to_arrange(),
            "events": std::mem::take(&mut self.events),
            "log_length": self.log.entries().len(),
            "clock": {
                "first": self.referee.time_left_ms(Seat::First, self.now_ms),
                "second": self.referee.time_left_ms(Seat::Second, self.now_ms),
                "running": running,
            },
            "result": verdict.outcome(),
            "verdict": running.is_none().then(|| format!("{verdict:?}")),
        })
    }

    fn let_the_bot_play(&mut self) {
        while self.state().outcome.is_none() {
            // A master who must show a milled card has no choice, so the page does it.
            let seat = match (self.log.awaited(), self.state().awaiting) {
                (Some(BOT), _) => BOT,
                (Some(HUMAN), Awaiting::Mill(_)) => HUMAN,
                _ => break,
            };
            let action = self.bot_action(seat);
            self.play(seat, action)
                .expect("the bot only takes legal actions");
        }
        if self.log.expected() == Some(Expected::Close) {
            self.close();
        }
    }

    /// Both masters open their secrets. Only then the referee calls the match finished.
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
        while step(rules(), self.state(), seat, &action) == Err(Illegal::CannotPay) {
            let Some(source) = self.wellspring_to_pay(seat, &action) else {
                break;
            };
            self.send(
                seat,
                Message::Move {
                    action: Action::Channel { source },
                    reveal: None,
                },
            );
        }
        step(rules(), self.state(), seat, &action)?;
        let deck = &self.sides[seat as usize].deck;
        let shown = action.shown_card();
        let reveal =
            shown.and_then(|(position, _)| deck.reveal(self.state().master(seat), position));
        self.send(seat, Message::Move { action, reveal });
        self.settle_reshuffles();
        Ok(())
    }

    /// After a reshuffle the opponent gives a fresh random value, and the owner commits to the
    /// new deck order. Both sides are in this module, so it happens at once.
    fn settle_reshuffles(&mut self) {
        while self.log.expected() == Some(Expected::ChainLink) {
            let giver = self
                .log
                .awaited()
                .expect("a chain link is awaited from a master");
            let owner = giver.other();
            let link = self.sides[giver as usize]
                .chain
                .reveal_next()
                .expect("the chain is longer than a demo match");
            self.send(giver, Message::ChainLink { value: Bytes(link) });

            let own_state = self.state().master(owner).clone();
            let deck = &mut self.sides[owner as usize].deck;
            deck.reshuffle(&own_state, &link);
            let root = Bytes(deck.root());
            self.send(owner, Message::DeckRoot { root });
        }
    }

    /// A ready wellspring of `seat`, one of the card's own elements before any other.
    fn wellspring_to_pay(&self, seat: Seat, action: &Action) -> Option<bestiarium::state::FieldId> {
        let cost = match action {
            Action::Invoke { card, x, .. } => {
                let mut cost = rules().card(*card)?.cost.clone();
                cost.add(Element::Normal, *x);
                cost
            }
            Action::Activate {
                source, ability, ..
            } => {
                let card = rules().card(self.state().field.get(source)?.card)?;
                card.abilities().get(*ability as usize)?.cost.clone()
            }
            Action::PayUpkeep => {
                let asking = self.state().field.get(self.state().upkeep_due.first()?)?;
                rules().card(asking.card)?.upkeep.as_ref()?.cost.clone()
            }
            _ => return None,
        };
        let ready = self.state().field.iter().filter_map(|(&id, on_field)| {
            match rules().card(on_field.card)?.kind {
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

    fn send(&mut self, seat: Seat, message: Message) {
        let text = self.describe(&message);
        let entry = self.log.sign(&self.sides[seat as usize].key, seat, message);
        let hash = Bytes(entry.hash());
        self.log
            .append(entry.clone())
            .expect("this module only sends messages it has checked");
        self.referee
            .receive(entry, self.now_ms)
            .expect("the referee is asked for the time before a master sends");
        self.events
            .push(json!({ "seat": seat, "text": text, "hash": hash }));
    }

    /// Attack and health left of each Bestia on the field, as the engine counts them.
    fn bestia_numbers(&self) -> BTreeMap<u32, (i32, i32)> {
        let numbers_of = |id: &bestiarium::state::FieldId| {
            Some((id.0, self.state().bestia_numbers(rules(), *id)?))
        };
        self.state().field.keys().filter_map(numbers_of).collect()
    }

    fn state(&self) -> &GameState {
        self.log.state()
    }

    /// The top cards of the human's deck while the human may put them in an order.
    fn cards_to_arrange(&self) -> Vec<CardId> {
        let master = self.state().master(HUMAN);
        let deck = &self.sides[HUMAN as usize].deck;
        let top = master.drawn..master.drawn + master.to_arrange;
        top.filter_map(|draw_number| Some(deck.reveal(master, draw_number)?.card))
            .collect()
    }

    /// What the simple opponent would do in the place of `seat`.
    fn bot_action(&self, seat: Seat) -> Action {
        let own_state = self.state().master(seat);
        let deck = &self.sides[seat as usize].deck;
        let card_drawn_as = |draw_number| {
            let reveal = deck.reveal(own_state, draw_number);
            reveal.expect("a drawn card has a place in the deck").card
        };
        bot::choose(
            rules(),
            self.state(),
            seat,
            &self.hand(seat),
            &card_drawn_as,
        )
    }

    fn hand(&self, seat: Seat) -> Vec<(u32, CardId)> {
        self.sides[seat as usize]
            .deck
            .hand(self.state().master(seat))
    }

    fn describe(&self, message: &Message) -> String {
        let name = |card: CardId| rules().card(card).map_or("?", |card| card.name.as_str());
        let on_field = |id| {
            self.state()
                .field
                .get(&id)
                .map_or("?", |on_field| name(on_field.card))
        };
        let count = |n: usize, what: &str| match n {
            0 => format!("does not {what}"),
            1 => format!("{what}s with 1 Bestia"),
            n => format!("{what}s with {n} Bestias"),
        };
        match message {
            Message::Commit { .. } => "commits to a deck and its random values".into(),
            Message::ChainLink { .. } => "gives a fresh random value for the reshuffle".into(),
            Message::RevealPublic { .. } => "opens the public random value".into(),
            Message::DeckRoot { .. } => "commits to the order of the shuffled deck".into(),
            Message::Close { .. } => "opens the secret and the deck list".into(),
            Message::Move { action, .. } => match action {
                Action::Keep => "keeps the start hand".into(),
                Action::Mulligan => "shuffles the start hand back and draws one card fewer".into(),
                Action::Pass => "passes".into(),
                Action::Concede => "concedes".into(),
                Action::Channel { source } => format!("channels {}", on_field(*source)),
                Action::PlayWellspring { card, .. } => format!("plays {}", name(*card)),
                Action::Discard { card, .. } => format!("discards {}", name(*card)),
                Action::Activate { source, .. } => format!("uses {}", on_field(*source)),
                Action::Mill { card, .. } => {
                    format!("puts {} from the deck into the grave", name(*card))
                }
                Action::Arrange { top, bottom } => format!(
                    "looks at the top of the deck: {} on top, {} under the deck",
                    top.len(),
                    bottom.len()
                ),
                Action::FormPack { front, behind } => {
                    format!(
                        "forms a pack: {} in front of {}",
                        on_field(*front),
                        on_field(*behind)
                    )
                }
                Action::PayUpkeep => "pays an upkeep".to_string(),
                Action::SkipUpkeep => "does not pay an upkeep".to_string(),
                Action::Attack { attackers } => count(attackers.len(), "attack"),
                Action::Guard { guards } => count(guards.len(), "guard"),
                Action::Invoke { card, target, .. } => match target {
                    None => format!("invokes {}", name(*card)),
                    Some(Target::Master(HUMAN)) => format!("invokes {} at you", name(*card)),
                    Some(Target::Master(_)) => format!("invokes {} at the opponent", name(*card)),
                    Some(Target::Bestia(id) | Target::Fixture(id)) => {
                        format!("invokes {} at {}", name(*card), on_field(*id))
                    }
                    Some(Target::Spell(id)) => {
                        let spell = self.state().chain.iter().find(|spell| spell.id == *id);
                        format!(
                            "invokes {} at {}",
                            name(*card),
                            spell.map_or("?", |s| name(s.card))
                        )
                    }
                },
            },
        }
    }
}

/// One copy of each cheap card of `element` and of each very cheap card of no element, so a
/// match shows many cards. Two wellsprings come with every three of them.
fn mono_deck(element: Element) -> Vec<CardId> {
    let is_wellspring =
        |kind: &CardKind| matches!(kind, CardKind::Wellspring { element: e } if *e == element);
    let wellspring = rules()
        .cards()
        .find(|card| is_wellspring(&card.kind))
        .expect("each demo element has a wellspring");
    let is_in_deck = |card: &&CardDef| {
        let (cost, of_element) = (card.cost.total(), card.cost.amount(element));
        let has_no_element = cost == card.cost.amount(Element::Normal);
        (of_element > 0 && cost <= DEAREST_CARD_OF_ELEMENT)
            || (has_no_element && (1..=DEAREST_CARD_OF_NO_ELEMENT).contains(&cost))
    };
    let mut deck: Vec<CardId> = rules()
        .cards()
        .filter(is_in_deck)
        .map(|card| card.id)
        .collect();
    let wellsprings = deck.len() * 2 / 3;
    deck.extend(vec![wellspring.id; wellsprings]);
    deck
}

#[cfg(test)]
mod tests {
    use super::*;

    const START: u64 = 5_000;

    /// The human seat plays like the bot and answers at once, until the referee has a verdict.
    fn play_out(session: &mut Session) -> Value {
        let mut view = session.view();
        for _ in 0..2000 {
            if !view["verdict"].is_null() {
                break;
            }
            let action = session.bot_action(HUMAN);
            view = session.act(action, START);
            assert!(view.get("error").is_none(), "{view}");
        }
        view
    }

    #[test]
    fn a_whole_game_ends_with_a_verdict_of_the_referee() {
        let mut session = Session::new("a test seed", [Element::Fire, Element::Water], START);
        let view = session.view();
        assert_eq!(
            view["hand"].as_array().unwrap().len() as u32,
            session.state().master(HUMAN).hand_size
        );
        let view = play_out(&mut session);
        let verdict = view["verdict"].as_str().expect("the game ends");
        assert!(verdict.starts_with("Finished("), "{verdict}");
        assert_eq!(view["result"], json!(session.state().outcome));
    }

    #[test]
    fn a_game_with_reshuffles_ends_with_a_clean_verdict() {
        // With this seed the human draws and plays the one Turning Season of the earth deck.
        let seed = "a test seed 1";
        let mut session = Session::new(seed, [Element::Earth, Element::Fire], START);
        let view = play_out(&mut session);
        assert!(!session.state().master(HUMAN).reshuffles.is_empty());
        let verdict = view["verdict"].as_str().expect("the game ends");
        assert!(verdict.starts_with("Finished("), "{verdict}");
    }

    #[test]
    fn the_human_loses_when_the_time_runs_out() {
        let mut session = Session::new("a test seed", [Element::Fire, Element::Water], START);
        let view = session.tick(START + CLOCK.bank_ms - 1);
        assert_eq!(view["clock"]["running"], json!(HUMAN));
        assert_eq!(view["clock"]["first"], json!(1));
        assert!(view["verdict"].is_null());

        let view = session.tick(START + CLOCK.bank_ms);
        assert_eq!(view["verdict"], json!("TimedOut(First)"));
        assert_eq!(view["result"], json!({ "won": "second" }));

        let entries = session.log.entries().len();
        let view = session.act(Action::Pass, START + CLOCK.bank_ms);
        assert_eq!(view["verdict"], json!("TimedOut(First)"));
        assert_eq!(session.log.entries().len(), entries);
    }

    #[test]
    fn an_illegal_action_is_answered_with_an_error_and_changes_nothing() {
        let mut session = Session::new("a test seed", [Element::Fire, Element::Water], START);
        session.view();
        let entries = session.log.entries().len();
        let answer = session.act(Action::Attack { attackers: vec![] }, START);
        assert!(answer.get("error").is_some());
        assert_eq!(session.log.entries().len(), entries);
    }

    #[test]
    fn every_demo_element_has_a_legal_deck() {
        use Element::*;
        for element in [Fire, Water, Earth, Wind, Holy, Shadow] {
            assert!(rules().is_legal_deck(&mono_deck(element)), "{element:?}");
        }
    }
}
