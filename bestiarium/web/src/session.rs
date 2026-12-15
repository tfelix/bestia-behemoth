//! One match of the human master against the simple opponent. A [`Table`] deals both sides, and
//! still every message goes through the signed log, as it would between two machines.

use bestiarium::action::Action;
use bestiarium::card::{CardDef, CardId, CardKind};
use bestiarium::element::Element;
use bestiarium::options::options;
use bestiarium::rules::RuleSet;
use bestiarium::state::{FieldId, GameState, Seat, Target};
use bestiarium::table::{Refusal, Table};
use bestiarium::text::rules_text;
use bestiarium::transcript::{Bytes, ClockRules, Message, Verdict};
use serde_json::{Value, json};
use std::collections::BTreeMap;
use std::sync::OnceLock;

const RULES_JSON: &[u8] = include_bytes!("../../rules/first-hunt.json");
const HUMAN: Seat = Seat::First;
const BOT: Seat = Seat::Second;
const DEAREST_CARD_OF_ELEMENT: u32 = 4;
const DEAREST_CARD_OF_NO_ELEMENT: u32 = 1;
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

pub struct Session {
    table: Table<'static>,
    /// How many entries of the log the page has already seen as events.
    described: usize,
}

impl Session {
    /// All secrets follow from `seed`, which the page takes from the browser's random source.
    /// The beacon does too: a real match waits for a public beacon round instead.
    pub fn new(seed: &str, deck_elements: [Element; 2], now_ms: u64) -> Session {
        let decks = deck_elements.map(mono_deck);
        let table = Table::open(rules(), decks, seed.as_bytes(), CLOCK, now_ms);
        let mut session = Session {
            table,
            described: 0,
        };
        session.let_the_bot_play(now_ms);
        session
    }

    pub fn act(&mut self, action: Action, now_ms: u64) -> Value {
        match self.table.act(HUMAN, action, now_ms) {
            Ok(()) | Err(Refusal::MatchIsOver) => {}
            Err(Refusal::NotYourMove) => return json!({ "error": "it is not your move" }),
            Err(Refusal::Illegal(illegal)) => return json!({ "error": format!("{illegal:?}") }),
        }
        self.let_the_bot_play(now_ms);
        self.view()
    }

    pub fn tick(&mut self, now_ms: u64) -> Value {
        self.table.tick(now_ms);
        self.view()
    }

    pub fn view(&mut self) -> Value {
        let hand = self.table.hand(HUMAN);
        let verdict = self.table.verdict();
        let running = match verdict {
            Verdict::Running { awaited, .. } => Some(awaited),
            _ => None,
        };
        json!({
            "state": self.state(),
            "hand": hand.iter().map(|&(position, card)| json!({ "position": position, "card": card })).collect::<Vec<_>>(),
            "options": options(rules(), self.state(), HUMAN, &hand),
            "human": HUMAN,
            "numbers": self.table.bestia_numbers(),
            "arrange": self.table.cards_to_arrange(HUMAN),
            "events": self.events(),
            "log_length": self.table.entries().len(),
            "clock": {
                "first": self.table.time_left_ms(Seat::First),
                "second": self.table.time_left_ms(Seat::Second),
                "running": running,
            },
            "result": verdict.outcome(),
            "verdict": running.is_none().then(|| format!("{verdict:?}")),
        })
    }

    fn let_the_bot_play(&mut self, now_ms: u64) {
        while self.table.awaited() == Some(BOT) && self.state().outcome.is_none() {
            let action = self.bot_action(BOT);
            self.table
                .act(BOT, action, now_ms)
                .expect("the bot only takes legal actions");
        }
    }

    /// What happened since the page last got a view.
    fn events(&mut self) -> Vec<Value> {
        let entries = &self.table.entries()[self.described..];
        let events = entries
            .iter()
            .map(|entry| {
                let text = self.describe(&entry.message);
                json!({ "seat": entry.seat, "text": text, "hash": Bytes(entry.hash()) })
            })
            .collect();
        self.described = self.table.entries().len();
        events
    }

    fn state(&self) -> &GameState {
        self.table.state()
    }

    /// What the simple opponent would do in the place of `seat`.
    fn bot_action(&self, seat: Seat) -> Action {
        self.table.bot_action(seat)
    }

    fn describe(&self, message: &Message) -> String {
        let name = |card: CardId| rules().card(card).map_or("?", |card| card.name.as_str());
        let on_field = |id: FieldId| self.table.field_card(id).map_or("?", name);
        let count = |n: usize, what: &str| match n {
            0 => format!("does not {what}"),
            1 => format!("{what}s with 1 Bestia"),
            n => format!("{what}s with {n} Bestias"),
        };
        match message {
            Message::Commit { .. } => "commits to a deck and its random values".into(),
            Message::ChainLink { .. } => {
                "gives a fresh random value for a pick or a reshuffle".into()
            }
            Message::RevealPublic { .. } => "opens the public random value".into(),
            Message::DeckRoot { .. } => "commits to the order of the shuffled deck".into(),
            Message::Close { .. } => "opens the secret and the deck list".into(),
            Message::Move { action, .. } => match action {
                Action::Keep => "keeps the start hand".into(),
                Action::Mulligan => "shuffles the start hand back and draws one card fewer".into(),
                Action::Pass => "passes".into(),
                Action::Pick { .. } => "gives a fresh random value for a pick".into(),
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
                        let spell = self.table.spell_card(*id).map_or("?", name);
                        format!("invokes {} at {spell}", name(*card))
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

        let entries = session.table.entries().len();
        let view = session.act(Action::Pass, START + CLOCK.bank_ms);
        assert_eq!(view["verdict"], json!("TimedOut(First)"));
        assert_eq!(session.table.entries().len(), entries);
    }

    #[test]
    fn an_illegal_action_is_answered_with_an_error_and_changes_nothing() {
        let mut session = Session::new("a test seed", [Element::Fire, Element::Water], START);
        session.view();
        let entries = session.table.entries().len();
        let answer = session.act(Action::Attack { attackers: vec![] }, START);
        assert!(answer.get("error").is_some());
        assert_eq!(session.table.entries().len(), entries);
    }

    #[test]
    fn every_demo_element_has_a_legal_deck() {
        use Element::*;
        for element in [Fire, Water, Earth, Wind, Holy, Shadow] {
            assert!(rules().is_legal_deck(&mono_deck(element)), "{element:?}");
        }
    }
}
