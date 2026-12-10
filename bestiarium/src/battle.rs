//! The battle of a turn: the active master attacks, the other one guards, then both sides clash.

use crate::action::{GuardOrder, Illegal};
use crate::card::{CardKind, Keyword};
use crate::effect::Source;
use crate::rules::RuleSet;
use crate::state::{Awaiting, Battle, FieldId, GameState, Phase, Seat, Target};
use std::collections::BTreeSet;

impl GameState {
    pub(crate) fn declare_attackers(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        attackers: &[FieldId],
    ) -> Result<(), Illegal> {
        if attackers.is_empty() {
            self.enter(Phase::SecondMain);
            return Ok(());
        }
        let mut seen = BTreeSet::new();
        for &id in attackers {
            if !self.can_attack(rules, seat, id) || !seen.insert(id) {
                return Err(Illegal::BadAttacker(id));
            }
        }
        for &id in attackers {
            if !self.has_keyword(rules, id, Keyword::Watchful) {
                self.field
                    .entry(id)
                    .and_modify(|bestia| bestia.exhausted = true);
            }
        }
        self.battle.attackers = attackers.to_vec();
        self.awaiting = Awaiting::Initiative(self.active);
        Ok(())
    }

    fn can_attack(&self, rules: &RuleSet, seat: Seat, id: FieldId) -> bool {
        self.field
            .get(&id)
            .is_some_and(|bestia| bestia.master == seat && !bestia.exhausted)
            && self.is_bestia(rules, id)
            && !self.is_drowsy(rules, id)
            && !self.has_keyword(rules, id, Keyword::Rooted)
    }

    /// A Bestia that entered the field this turn, unless it has Eager from its card or from a
    /// Relic or Sigil.
    pub(crate) fn is_drowsy(&self, rules: &RuleSet, id: FieldId) -> bool {
        self.field.get(&id).is_some_and(|bestia| bestia.drowsy)
            && !self.has_keyword(rules, id, Keyword::Eager)
    }

    pub(crate) fn declare_guards(
        &mut self,
        rules: &RuleSet,
        seat: Seat,
        orders: &[GuardOrder],
    ) -> Result<(), Illegal> {
        let mut seen = BTreeSet::new();
        for order in orders {
            if !self.can_guard(rules, seat, *order) || !seen.insert(order.guard) {
                return Err(Illegal::BadGuard(order.guard));
            }
        }
        for order in orders {
            let guards_of_it = orders
                .iter()
                .filter(|o| o.attacker == order.attacker)
                .count();
            if guards_of_it < self.guards_needed(rules, order.attacker) {
                return Err(Illegal::BadGuard(order.guard));
            }
        }
        for order in orders {
            self.battle
                .guards
                .entry(order.attacker)
                .or_default()
                .push(order.guard);
        }
        self.awaiting = Awaiting::Initiative(self.active);
        Ok(())
    }

    fn can_guard(&self, rules: &RuleSet, seat: Seat, order: GuardOrder) -> bool {
        let GuardOrder { guard, attacker } = order;
        let is_ready_and_own = self
            .field
            .get(&guard)
            .is_some_and(|bestia| bestia.master == seat && !bestia.exhausted);
        let reaches = !self.has_keyword(rules, attacker, Keyword::Soaring)
            || self.has_keyword(rules, guard, Keyword::Soaring)
            || self.has_keyword(rules, guard, Keyword::Skyguard);
        let guard_card = self.field.get(&guard).and_then(|g| rules.card(g.card));
        let is_kept_off = guard_card.is_some_and(|card| self.is_immune_to(rules, attacker, card))
            || self.strides_past(rules, attacker, seat);
        is_ready_and_own
            && !is_kept_off
            && self.is_bestia(rules, guard)
            && self.battle.attackers.contains(&attacker)
            && self.field.contains_key(&attacker)
            && reaches
    }

    /// How many guards an attacker needs at least: 1, or more with Daunting.
    fn guards_needed(&self, rules: &RuleSet, attacker: FieldId) -> usize {
        let daunting = self
            .keywords_of(rules, attacker)
            .filter_map(|keyword| match keyword {
                Keyword::Daunting(guards) => Some(guards as usize),
                _ => None,
            });
        daunting.max().unwrap_or(1)
    }

    /// True if the attacker has Stride for an element the defender has a Wellspring of.
    fn strides_past(&self, rules: &RuleSet, attacker: FieldId, defender: Seat) -> bool {
        let has_wellspring_of = |element| {
            self.field.values().any(|card| {
                let kind = rules.card(card.card).map(|def| &def.kind);
                card.master == defender
                    && matches!(kind, Some(CardKind::Wellspring { element: e }) if *e == element)
            })
        };
        self.keywords_of(rules, attacker).any(
            |keyword| matches!(keyword, Keyword::Stride(element) if has_wellspring_of(element)),
        )
    }

    /// Bestias with Pounce strike first. A Bestia that dies from that does not strike back.
    pub(crate) fn clash(&mut self, rules: &RuleSet) {
        let fighters: Vec<FieldId> = self
            .battle
            .attackers
            .iter()
            .chain(self.battle.guards.values().flatten())
            .copied()
            .collect();
        let pounces = |state: &GameState, id| state.has_keyword(rules, id, Keyword::Pounce);
        if fighters.iter().any(|&id| pounces(self, id)) {
            self.strike_round(rules, |state, id| pounces(state, id));
            self.strike_round(rules, |state, id| !pounces(state, id));
        } else {
            self.strike_round(rules, |_, _| true);
        }
        self.battle = Battle::default();
    }

    /// All `strikers` deal their damage at the same moment, then the dead are buried.
    fn strike_round(&mut self, rules: &RuleSet, strikers: impl Fn(&GameState, FieldId) -> bool) {
        let mut hits: Vec<(FieldId, Target, i32)> = Vec::new();
        for &attacker in &self.battle.attackers {
            if !self.field.contains_key(&attacker) {
                continue;
            }
            let attacker_strikes = strikers(self, attacker) && self.attack_of(rules, attacker) > 0;
            match self.battle.guards.get(&attacker) {
                None if attacker_strikes => hits.push((
                    attacker,
                    Target::Master(self.active.other()),
                    self.attack_of(rules, attacker),
                )),
                None => {}
                Some(guards) => {
                    let standing: Vec<FieldId> = guards
                        .iter()
                        .copied()
                        .filter(|g| self.field.contains_key(g))
                        .collect();
                    if attacker_strikes {
                        let on_guards = self.hits_on_guards(rules, attacker, &standing);
                        hits.extend(
                            on_guards
                                .into_iter()
                                .map(|(to, damage)| (attacker, to, damage)),
                        );
                    }
                    for &guard in standing.iter().filter(|&&g| strikers(self, g)) {
                        hits.push((
                            guard,
                            Target::Bestia(attacker),
                            self.attack_of(rules, guard).max(0),
                        ));
                    }
                }
            }
        }
        for (striker, target, damage) in hits {
            let Some(on_field) = self.field.get(&striker) else {
                continue;
            };
            let source = Source {
                card: on_field.card,
                master: on_field.master,
                on_field: Some(striker),
                x: 0,
            };
            self.deal_damage(rules, source, target, damage);
        }
        self.settle(rules);
    }

    /// A guarded attacker kills its guards in order. Damage left over is wasted on the last
    /// guard, or goes to the defending master with Overrun.
    fn hits_on_guards(
        &self,
        rules: &RuleSet,
        attacker: FieldId,
        standing_guards: &[FieldId],
    ) -> Vec<(Target, i32)> {
        let overruns = self.has_keyword(rules, attacker, Keyword::Overrun);
        let mut damage_left = self.attack_of(rules, attacker);
        let mut hits = Vec::new();
        for (index, &guard) in standing_guards.iter().enumerate() {
            let is_last = index + 1 == standing_guards.len();
            let lethal = self.health_left(rules, guard).max(0);
            let dealt = if is_last && !overruns {
                damage_left
            } else {
                damage_left.min(lethal)
            };
            hits.push((Target::Bestia(guard), dealt));
            damage_left -= dealt;
        }
        if overruns && damage_left > 0 {
            hits.push((Target::Master(self.active.other()), damage_left));
        }
        hits
    }
}
