#![allow(dead_code)]

pub mod bot;
pub mod duel;

use bestiarium::action::{Action, GuardOrder, Illegal};
use bestiarium::card::CardId;
use bestiarium::kernel::{start, step};
use bestiarium::rules::RuleSet;
use bestiarium::state::{Awaiting, FieldId, GameState, Phase, Seat, Target};
use bestiarium::transcript::Bytes;

pub const FIRE_SPRING: CardId = CardId(1);
pub const WATER_SPRING: CardId = CardId(2);
pub const GRUNT: CardId = CardId(10);
pub const WALL: CardId = CardId(11);
pub const HAWK: CardId = CardId(12);
pub const ARCHER: CardId = CardId(13);
pub const LANCER: CardId = CardId(14);
pub const MAMMOTH: CardId = CardId(15);
pub const SENTINEL: CardId = CardId(16);
pub const CHARGER: CardId = CardId(17);
pub const SPARKER: CardId = CardId(18);
pub const MARTYR: CardId = CardId(19);
pub const COSTLY: CardId = CardId(20);
pub const BOLT: CardId = CardId(30);
pub const HUSH: CardId = CardId(31);
pub const GROWTH: CardId = CardId(32);
pub const DOOM: CardId = CardId(33);
pub const INSIGHT: CardId = CardId(34);
pub const BALM: CardId = CardId(35);
pub const DAZE: CardId = CardId(36);
pub const RENEWAL: CardId = CardId(37);
pub const BANNER: CardId = CardId(40);
pub const UPDRAFT: CardId = CardId(41);
pub const GLOOM: CardId = CardId(42);
pub const SPUR: CardId = CardId(43);
pub const SHATTER: CardId = CardId(44);
pub const PINGER: CardId = CardId(45);
pub const FORGE: CardId = CardId(46);
pub const FONT: CardId = CardId(47);
pub const VIPER: CardId = CardId(48);
pub const LEECHER: CardId = CardId(49);
pub const LURKER: CardId = CardId(50);
pub const CHARMED_ELK: CardId = CardId(51);
pub const WRAITH: CardId = CardId(52);
pub const GOLEM: CardId = CardId(53);
pub const BRUTE: CardId = CardId(54);
pub const MARSH_STRIDER: CardId = CardId(55);
pub const ASH_WALKER: CardId = CardId(56);
pub const FLARE: CardId = CardId(57);
pub const EMBER: CardId = CardId(58);
pub const TROLL: CardId = CardId(59);
pub const EXILE: CardId = CardId(60);
pub const TERROR: CardId = CardId(61);
pub const BOMB: CardId = CardId(62);
pub const FIREBREATHER: CardId = CardId(63);
pub const BLAZE: CardId = CardId(64);
pub const MANA_IDOL: CardId = CardId(65);
pub const HUNGRY_BEAST: CardId = CardId(66);
pub const MIRAGE: CardId = CardId(67);
pub const ERODE: CardId = CardId(68);
pub const OMEN: CardId = CardId(69);
pub const WOLF: CardId = CardId(70);

/// A match where a master holds whatever card the test names: the kernel does not know hands.
pub struct Table {
    pub rules: RuleSet,
    pub state: GameState,
}

impl Table {
    pub fn new() -> Table {
        Table::with_decks([40, 40])
    }

    pub fn with_decks(deck_sizes: [u32; 2]) -> Table {
        let mut table = Table::before_the_start_hands(deck_sizes);
        table.act(Seat::First, Action::Keep);
        table.act(Seat::Second, Action::Keep);
        table
    }

    /// The match as it waits for the first master to keep the hand or to take a new one.
    pub fn before_the_start_hands(deck_sizes: [u32; 2]) -> Table {
        let rules = RuleSet::from_json(include_bytes!("test_rules.json")).unwrap();
        let state = start(&rules, deck_sizes, Seat::First);
        Table { rules, state }
    }

    pub fn act(&mut self, seat: Seat, action: Action) {
        self.state = self.attempt(seat, action).unwrap();
        self.give_picks();
    }

    /// Cards from the middle of a deck wait for a random value. Tests give it at once, as a
    /// table does, unless they look at the wait itself.
    pub fn give_picks(&mut self) {
        while let Awaiting::Pick(giver) = self.state.awaiting {
            self.state = self.attempt(giver, self.pick()).unwrap();
        }
    }

    pub fn pick(&self) -> Action {
        Action::Pick {
            value: Bytes(self.state.hash()),
        }
    }

    pub fn attempt(&self, seat: Seat, action: Action) -> Result<GameState, Illegal> {
        step(&self.rules, &self.state, seat, &action)
    }

    /// Takes the one action that changes nothing: pass, attack or guard with nobody, discard.
    pub fn idle(&mut self) {
        let (seat, action) = match self.state.awaiting {
            Awaiting::Mulligan(seat) => (seat, Action::Keep),
            Awaiting::Initiative(seat) => (seat, Action::Pass),
            Awaiting::Attackers(seat) => (seat, Action::Attack { attackers: vec![] }),
            Awaiting::Guards(seat) => (seat, Action::Guard { guards: vec![] }),
            Awaiting::Upkeep(seat) => (seat, Action::SkipUpkeep),
            Awaiting::Mill(seat) => (
                seat,
                Action::Mill {
                    position: self.state.master(seat).to_mill[0],
                    card: GRUNT,
                },
            ),
            Awaiting::Arrange(seat) => (
                seat,
                Action::Arrange {
                    top: (0..self.state.master(seat).to_arrange).collect(),
                    bottom: Vec::new(),
                },
            ),
            Awaiting::Discard(seat) => (
                seat,
                Action::Discard {
                    position: self.hand_position(seat),
                    card: GRUNT,
                },
            ),
            Awaiting::Pick(seat) => (seat, self.pick()),
        };
        self.act(seat, action);
    }

    pub fn skip_to(&mut self, phase: Phase) {
        while !(self.state.phase == phase && self.state.passes_in_a_row == 0) {
            self.idle();
        }
    }

    pub fn next_turn(&mut self) {
        let turn = self.state.turn;
        while self.state.turn == turn {
            self.idle();
        }
    }

    /// Both masters pass once: the top spell happens, or the phase ends.
    pub fn both_pass(&mut self) {
        self.idle();
        self.idle();
    }

    /// First summons `attackers` in turn 1 and Second summons `guards` in turn 2.
    /// The table is then in turn 3, where the attackers are no longer drowsy.
    pub fn with_armies(
        attackers: &[CardId],
        guards: &[CardId],
    ) -> (Table, Vec<FieldId>, Vec<FieldId>) {
        let mut table = Table::new();
        table.skip_to(Phase::FirstMain);
        let attackers = attackers
            .iter()
            .map(|&card| table.summon(Seat::First, card))
            .collect();
        table.next_turn();
        table.skip_to(Phase::FirstMain);
        let guards = guards
            .iter()
            .map(|&card| table.summon(Seat::Second, card))
            .collect();
        table.next_turn();
        (table, attackers, guards)
    }

    /// Plays a Wellspring, exhausts it for mana and invokes `card` with it.
    pub fn pay_and_invoke(
        &mut self,
        seat: Seat,
        spring: CardId,
        card: CardId,
        target: Option<Target>,
    ) {
        let source = self.wellspring(seat, spring);
        self.act(seat, Action::Channel { source });
        self.invoke(seat, card, target);
    }

    pub fn wellspring(&mut self, seat: Seat, card: CardId) -> FieldId {
        let position = self.hand_position(seat);
        self.act(seat, Action::PlayWellspring { position, card });
        self.newest_on_field()
    }

    pub fn invoke(&mut self, seat: Seat, card: CardId, target: Option<Target>) {
        self.act(seat, self.invoke_action(seat, card, target));
    }

    pub fn invoke_action(&self, seat: Seat, card: CardId, target: Option<Target>) -> Action {
        Action::Invoke {
            position: self.hand_position(seat),
            card,
            target,
            x: 0,
        }
    }

    /// Invokes a Bestia and lets it enter the field.
    pub fn summon(&mut self, seat: Seat, card: CardId) -> FieldId {
        self.invoke(seat, card, None);
        self.both_pass();
        self.newest_on_field()
    }

    /// Uses the first ability of `source` and lets it happen.
    pub fn use_ability(&mut self, source: FieldId, target: Option<Target>) {
        let seat = self.state.field[&source].master;
        let ability = Action::Activate {
            source,
            ability: 0,
            target,
        };
        self.act(seat, ability);
        self.both_pass();
    }

    pub fn attack(&mut self, attackers: &[FieldId]) {
        self.skip_to(Phase::Attack);
        self.act(
            self.state.active,
            Action::Attack {
                attackers: attackers.to_vec(),
            },
        );
    }

    pub fn guard(&mut self, pairs: &[(FieldId, FieldId)]) {
        self.skip_to(Phase::Guard);
        let guards = pairs
            .iter()
            .map(|&(guard, attacker)| GuardOrder { guard, attacker })
            .collect();
        self.act(self.state.active.other(), Action::Guard { guards });
    }

    pub fn clash(&mut self) {
        self.skip_to(Phase::SecondMain);
    }

    pub fn health(&self, seat: Seat) -> i32 {
        self.state.master(seat).health
    }

    pub fn is_on_field(&self, id: FieldId) -> bool {
        self.state.field.contains_key(&id)
    }

    fn hand_position(&self, seat: Seat) -> u32 {
        let mut hand = self.state.master(seat).hand();
        hand.next().expect("the test hand is empty")
    }

    fn newest_on_field(&self) -> FieldId {
        *self
            .state
            .field
            .keys()
            .next_back()
            .expect("the field is empty")
    }
}
