//! A master that plays the First Hunt set with simple choices, and its side of the commitments.

use bestiarium::action::Action;
use bestiarium::card::CardId;
use bestiarium::commit::{Digest, HashChain};
use bestiarium::rules::RuleSet;
use bestiarium::state::{GameState, Seat};
use bestiarium::transcript::PrivateDeck;

pub const RULES_JSON: &[u8] = include_bytes!("../../../../rules/first-hunt.json");
/// As long as a real beacon value.
pub const BEACON: &[u8; 32] = b"test beacon round 1 ............";
/// More reshuffles than a test match has.
const CHAIN_LENGTH: u32 = 64;

pub fn first_hunt() -> RuleSet {
    RuleSet::from_json(RULES_JSON).unwrap()
}

/// The fire master in the first seat against the earth master in the second.
pub fn fire_against_earth(rules: &RuleSet) -> [Master; 2] {
    [
        Master::new(rules, Seat::First, "Ember Vent", FIRE_DECK),
        Master::new(rules, Seat::Second, "Old Grove", EARTH_DECK),
    ]
}

pub const FIRE_DECK: &[&str] = &[
    "Cinderpup",
    "Sulphur Imp",
    "Wildfire Spirit",
    "Rain of Cinders",
    "Emberspitter",
    "Cinder Bolt",
    "Ashling",
    "Blaze Hound",
    "Scorch Lizard",
];
/// A deck that shuffles its grave back in.
pub const SEASON_DECK: &[&str] = &[
    "Sproutling",
    "Pebblit",
    "Burrow Boar",
    "Conehurler",
    "Rootsurge",
    "Turning Season",
    "Seedbearer",
    "Pack Instinct",
    "Old Map",
];
pub const EARTH_DECK: &[&str] = &[
    "Thornling",
    "Burrow Boar",
    "Grove Troll",
    "Mossback Stag",
    "Deep Roots",
    "Rootsurge",
    "Timber Wolf",
    "Bramble Boar",
    "Acorn Scout",
];

/// One side of the table: its secrets, its deck and a simple way to pick an action.
pub struct Master {
    pub seat: Seat,
    pub deck_list: Vec<CardId>,
    pub secret: Digest,
    pub public: Digest,
    pub deck: PrivateDeck,
    /// Random values for the opponent's picks.
    pub chain: HashChain,
    /// The opponent's part of every shuffle seed. A test may change it to cheat.
    pub opponent_public: Digest,
}

impl Master {
    /// A deck of 24 wellsprings and 4 copies of each named card.
    pub fn new(rules: &RuleSet, seat: Seat, wellspring: &str, cards: &[&str]) -> Master {
        let id_of = |name: &str| rules.cards().find(|card| card.name == name).unwrap().id;
        let mut deck_list = vec![id_of(wellspring); 24];
        for name in cards {
            deck_list.extend([id_of(name); 4]);
        }
        assert!(rules.is_legal_deck(&deck_list));

        let own = seat as u8 + 1;
        let (secret, public) = ([own; 32], [own + 10; 32]);
        let opponent_public = [seat.other() as u8 + 11; 32];
        let deck = PrivateDeck::new(&deck_list, &secret, &opponent_public, BEACON);
        Master {
            seat,
            deck_list,
            secret,
            public,
            deck,
            chain: HashChain::new([own + 20; 32], CHAIN_LENGTH),
            opponent_public,
        }
    }

    fn hand(&self, state: &GameState) -> Vec<(u32, CardId)> {
        self.deck.hand(state.master(self.seat))
    }

    pub fn choose(&self, rules: &RuleSet, state: &GameState) -> Action {
        let own_state = state.master(self.seat);
        let card_drawn_as = |draw_number| self.deck.reveal(own_state, draw_number).unwrap().card;
        bestiarium::bot::choose(rules, state, self.seat, &self.hand(state), &card_drawn_as)
    }
}
