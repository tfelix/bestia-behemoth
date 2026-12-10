//! The turn structure: who may act, what an action costs, and when a phase ends.

use crate::action::{Action, Illegal};
use crate::card::{CardDef, CardId, CardKind, Keyword, chosen_aim};
use crate::element::Mana;
use crate::rules::RuleSet;
use crate::state::{
    Awaiting, Battle, FieldCard, FieldId, GameState, MasterState, Phase, Reshuffle, Seat, Spell,
    SpellId, Target,
};
use std::collections::{BTreeMap, BTreeSet};

/// The state after both masters drew their start hand. `first` takes the first turn.
pub fn start(rules: &RuleSet, deck_sizes: [u32; 2], first: Seat) -> GameState {
    let master = |deck_size: u32| {
        let hand = rules.params.start_hand.min(deck_size);
        MasterState {
            health: rules.params.start_health,
            mana: Mana::default(),
            deck_size: deck_size - hand,
            hand_size: hand,
            drawn: hand,
            played_positions: BTreeSet::new(),
            reshuffles: Vec::new(),
            grave: Vec::new(),
            banished: Vec::new(),
            wellspring_played: false,
            drew_from_empty_deck: false,
        }
    };
    GameState {
        turn: 1,
        active: first,
        phase: Phase::Dawn,
        awaiting: Awaiting::Mulligan(first),
        passes_in_a_row: 0,
        first: master(deck_sizes[0]),
        second: master(deck_sizes[1]),
        field: BTreeMap::new(),
        chain: Vec::new(),
        battle: Battle::default(),
        next_id: 0,
        outcome: None,
    }
}

/// The state after `seat` takes `action`, or why the action is not allowed.
pub fn step(
    rules: &RuleSet,
    state: &GameState,
    seat: Seat,
    action: &Action,
) -> Result<GameState, Illegal> {
    if state.outcome.is_some() {
        return Err(Illegal::GameOver);
    }
    let mut next = state.clone();
    if *action == Action::Concede {
        next.outcome = Some(crate::state::Outcome::Won(seat.other()));
        return Ok(next);
    }
    if state.awaiting.seat() != seat {
        return Err(Illegal::NotYourMove);
    }
    match (state.awaiting, action) {
        (Awaiting::Mulligan(_), Action::Keep) => next.keep_hand(seat),
        (Awaiting::Mulligan(_), Action::Mulligan) => next.mulligan(seat)?,
        (Awaiting::Initiative(_), Action::Pass) => next.pass(rules),
        (Awaiting::Initiative(_), Action::Channel { source }) => {
            next.channel(rules, seat, *source)?
        }
        (Awaiting::Initiative(_), Action::PlayWellspring { position, card }) => {
            next.play_wellspring(rules, seat, *position, *card)?
        }
        (
            Awaiting::Initiative(_),
            Action::Invoke {
                position,
                card,
                target,
            },
        ) => next.invoke(rules, seat, *position, *card, *target)?,
        (
            Awaiting::Initiative(_),
            Action::Activate {
                source,
                ability,
                target,
            },
        ) => next.activate(rules, seat, *source, *ability, *target)?,
        (Awaiting::Attackers(_), Action::Attack { attackers }) => {
            next.declare_attackers(rules, seat, attackers)?
        }
        (Awaiting::Guards(_), Action::Guard { guards }) => {
            next.declare_guards(rules, seat, guards)?
        }
        (Awaiting::Discard(_), Action::Discard { position, card }) => {
            next.take_from_hand(seat, *position)?;
            next.master_mut(seat).grave.push(*card);
            next.end_dusk(rules);
        }
        _ => return Err(Illegal::NotAwaited),
    }
    next.settle(rules);
    Ok(next)
}

impl GameState {
    /// The master who starts decides first. The match begins when both have kept a hand.
    fn keep_hand(&mut self, seat: Seat) {
        self.awaiting = if seat == self.active {
            Awaiting::Mulligan(seat.other())
        } else {
            Awaiting::Initiative(self.active)
        };
    }

    /// Only counts and records the shuffle, like every reshuffle. The old draw numbers are used
    /// up, so the new hand gets new ones.
    fn mulligan(&mut self, seat: Seat) -> Result<(), Illegal> {
        let master = self.master_mut(seat);
        let next_hand = master.hand_size.checked_sub(1).filter(|&size| size > 0);
        let next_hand = next_hand.ok_or(Illegal::WrongTime)?;
        master.played_positions.extend(0..master.drawn);
        master.deck_size += master.hand_size;
        master.hand_size = 0;
        master.reshuffles.push(Reshuffle {
            drawn_before: master.drawn,
            returned: Vec::new(),
            whole_deck: true,
        });
        (0..next_hand).for_each(|_| self.draw(seat));
        Ok(())
    }

    fn pass(&mut self, rules: &RuleSet) {
        self.passes_in_a_row += 1;
        if self.passes_in_a_row < 2 {
            self.awaiting = Awaiting::Initiative(self.awaiting.seat().other());
            return;
        }
        self.passes_in_a_row = 0;
        if self.chain.is_empty() {
            self.end_phase(rules);
        } else {
            self.resolve_top_spell(rules);
            self.awaiting = Awaiting::Initiative(self.active);
        }
    }

    fn end_phase(&mut self, rules: &RuleSet) {
        match self.phase {
            Phase::Dawn => self.enter(Phase::FirstMain),
            Phase::FirstMain => self.enter(Phase::Attack),
            Phase::Attack => self.enter(Phase::Guard),
            Phase::Guard => {
                self.clash(rules);
                self.enter(Phase::SecondMain);
            }
            Phase::SecondMain => self.enter(Phase::Dusk),
            Phase::Dusk => self.end_dusk(rules),
        }
    }

    pub(crate) fn enter(&mut self, phase: Phase) {
        self.first.mana.clear();
        self.second.mana.clear();
        self.phase = phase;
        self.passes_in_a_row = 0;
        self.awaiting = match phase {
            Phase::Attack => Awaiting::Attackers(self.active),
            Phase::Guard => Awaiting::Guards(self.active.other()),
            _ => Awaiting::Initiative(self.active),
        };
    }

    fn end_dusk(&mut self, rules: &RuleSet) {
        if self.master(self.active).hand_size > rules.params.max_hand {
            self.awaiting = Awaiting::Discard(self.active);
            return;
        }
        for card in self.field.values_mut() {
            card.damage = 0;
            card.venomed = false;
            card.regrows = 0;
            card.attack_bonus = 0;
            card.health_bonus = 0;
        }
        self.turn += 1;
        self.active = self.active.other();
        self.begin_turn();
    }

    fn begin_turn(&mut self) {
        let active = self.active;
        for card in self.field.values_mut().filter(|card| card.master == active) {
            card.exhausted = false;
            card.drowsy = false;
        }
        self.master_mut(active).wellspring_played = false;
        self.draw(active);
        self.enter(Phase::Dawn);
    }

    pub(crate) fn draw(&mut self, seat: Seat) {
        let master = self.master_mut(seat);
        if master.deck_size == 0 {
            master.drew_from_empty_deck = true;
            return;
        }
        master.deck_size -= 1;
        master.hand_size += 1;
        master.drawn += 1;
    }

    fn channel(&mut self, rules: &RuleSet, seat: Seat, source: FieldId) -> Result<(), Illegal> {
        let wellspring = self.field.get_mut(&source).ok_or(Illegal::BadSource)?;
        let element = match rules.card(wellspring.card).map(|card| &card.kind) {
            Some(CardKind::Wellspring { element }) => *element,
            _ => return Err(Illegal::BadSource),
        };
        if wellspring.master != seat || wellspring.exhausted {
            return Err(Illegal::BadSource);
        }
        wellspring.exhausted = true;
        self.master_mut(seat).mana.add(element, 1);
        Ok(())
    }

    fn play_wellspring(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        position: u32,
        card: CardId,
    ) -> Result<(), Illegal> {
        let def = rules.card(card).ok_or(Illegal::UnknownCard)?;
        if !matches!(def.kind, CardKind::Wellspring { .. }) {
            return Err(Illegal::WrongCardKind);
        }
        if !self.is_own_main_with_empty_chain(seat) || self.master(seat).wellspring_played {
            return Err(Illegal::WrongTime);
        }
        self.take_from_hand(seat, position)?;
        self.master_mut(seat).wellspring_played = true;
        self.put_on_field(def, seat);
        Ok(())
    }

    fn invoke(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        position: u32,
        card: CardId,
        target: Option<Target>,
    ) -> Result<(), Illegal> {
        let def = rules.card(card).ok_or(Illegal::UnknownCard)?;
        let is_quick = match def.kind {
            CardKind::Wellspring { .. } => return Err(Illegal::WrongCardKind),
            CardKind::Quick { .. } => true,
            CardKind::Bestia { .. } => def.has_keyword(Keyword::Ambush),
            CardKind::Ritual { .. } | CardKind::Relic { .. } | CardKind::Sigil { .. } => false,
        };
        if !is_quick && !self.is_own_main_with_empty_chain(seat) {
            return Err(Illegal::WrongTime);
        }
        if !self.is_acceptable_target(rules, seat, def, target) {
            return Err(Illegal::BadTarget);
        }
        let mana_left = self
            .master(seat)
            .mana
            .after_paying(&def.cost)
            .ok_or(Illegal::CannotPay)?;
        self.take_from_hand(seat, position)?;
        self.master_mut(seat).mana = mana_left;
        let id = SpellId(self.fresh_id());
        self.chain.push(Spell {
            id,
            master: seat,
            card,
            target,
            ability: None,
            source: None,
        });
        self.passes_in_a_row = 0;
        Ok(())
    }

    fn activate(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        source: FieldId,
        number: u32,
        target: Option<Target>,
    ) -> Result<(), Illegal> {
        let own_card = self.field.get(&source).filter(|card| card.master == seat);
        let on_field = own_card.ok_or(Illegal::BadSource)?;
        let (card, is_exhausted) = (on_field.card, on_field.exhausted);
        let abilities = rules.card(card).map_or(&[][..], |card| card.abilities());
        let ability = abilities.get(number as usize).ok_or(Illegal::BadSource)?;
        if ability.exhaust && (is_exhausted || self.is_drowsy(rules, source)) {
            return Err(Illegal::BadSource);
        }
        let has_its_target = match (chosen_aim(&ability.effects), target) {
            (Some(aim), Some(target)) => {
                let source = rules.card(card).ok_or(Illegal::UnknownCard)?;
                self.is_legal_target(rules, seat, source, aim, target)
            }
            (None, None) => true,
            _ => false,
        };
        if !has_its_target {
            return Err(Illegal::BadTarget);
        }
        let mana_left = self.master(seat).mana.after_paying(&ability.cost);
        self.master_mut(seat).mana = mana_left.ok_or(Illegal::CannotPay)?;
        if ability.exhaust {
            self.field
                .entry(source)
                .and_modify(|card| card.exhausted = true);
        }
        if ability.sacrifice {
            self.bury(rules, source);
        }
        let id = SpellId(self.fresh_id());
        self.chain.push(Spell {
            id,
            master: seat,
            card,
            target,
            ability: Some(number),
            source: Some(source),
        });
        self.passes_in_a_row = 0;
        Ok(())
    }

    /// A Quick or Ritual needs its target. A Bestia may enter without one and skips that effect.
    fn is_acceptable_target(
        &self,
        rules: &RuleSet,
        seat: Seat,
        card: &CardDef,
        target: Option<Target>,
    ) -> bool {
        match (card.chosen_aim(), target) {
            (Some(aim), Some(target)) => self.is_legal_target(rules, seat, card, aim, target),
            (Some(_), None) => card.is_bestia(),
            (None, target) => target.is_none(),
        }
    }

    fn is_own_main_with_empty_chain(&self, seat: Seat) -> bool {
        self.active == seat
            && matches!(self.phase, Phase::FirstMain | Phase::SecondMain)
            && self.chain.is_empty()
    }

    fn take_from_hand(&mut self, seat: Seat, position: u32) -> Result<(), Illegal> {
        let master = self.master_mut(seat);
        if position >= master.drawn || !master.played_positions.insert(position) {
            return Err(Illegal::NotInHand);
        }
        master.hand_size -= 1;
        Ok(())
    }

    pub(crate) fn put_on_field(&mut self, card: &CardDef, master: Seat) -> FieldId {
        let id = FieldId(self.fresh_id());
        let entered = FieldCard {
            card: card.id,
            master,
            exhausted: false,
            drowsy: card.is_bestia() && !card.has_keyword(Keyword::Eager),
            damage: 0,
            attack_bonus: 0,
            health_bonus: 0,
            venomed: false,
            regrows: 0,
        };
        self.field.insert(id, entered);
        id
    }
}
