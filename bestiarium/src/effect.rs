//! What happens when a spell leaves the chain, and what the game cleans up after every action.

use crate::card::{Aim, CardKind, Effect, Keyword, Lasting, Side, chosen_aim};
use crate::rules::RuleSet;
use crate::state::{FieldId, GameState, Outcome, Reshuffle, Seat, Spell, Target};

impl GameState {
    pub(crate) fn is_legal_target(
        &self,
        rules: &RuleSet,
        chooser: Seat,
        aim: Aim,
        target: Target,
    ) -> bool {
        match (aim, target) {
            (Aim::Any, Target::Master(_)) => true,
            (Aim::Any | Aim::Bestia, Target::Bestia(id)) => self.is_bestia(rules, id),
            (Aim::OwnBestia, Target::Bestia(id)) => {
                self.is_bestia(rules, id) && self.field[&id].master == chooser
            }
            (Aim::EnemyBestia, Target::Bestia(id)) => {
                self.is_bestia(rules, id) && self.field[&id].master != chooser
            }
            (Aim::Fixture, Target::Fixture(id)) => self.is_fixture(rules, id),
            (Aim::Spell, Target::Spell(id)) => {
                let is_a_card = |spell: &Spell| spell.id == id && spell.ability.is_none();
                self.chain.iter().any(is_a_card)
            }
            _ => false,
        }
    }

    pub(crate) fn resolve_top_spell(&mut self, rules: &RuleSet) {
        let Some(spell) = self.chain.pop() else {
            return;
        };
        let card = rules
            .card(spell.card)
            .expect("only known cards get on the chain");
        let ability = spell
            .ability
            .and_then(|number| card.abilities().get(number as usize));
        let effects = ability.map_or(card.effects(), |ability| &ability.effects);
        let aim = chosen_aim(effects);
        // A target can be gone by now: the spell was on the chain while other spells happened.
        let target = spell.target.filter(|&target| {
            aim.is_some_and(|aim| self.is_legal_target(rules, spell.master, aim, target))
        });
        let lost_its_target = aim.is_some() && target.is_none();

        if ability.is_some() {
            // The card stays where it is, and the ability happens even if the card is gone.
            if lost_its_target {
                return;
            }
        } else if card.is_bestia() || card.is_fixture() {
            self.put_on_field(card, spell.master);
        } else {
            self.master_mut(spell.master).grave.push(spell.card);
            if lost_its_target {
                return;
            }
        }
        // An effect that lost its target finds `None` and does nothing.
        for effect in effects {
            self.apply(rules, spell.master, effect, target);
        }
    }

    fn apply(&mut self, rules: &RuleSet, master: Seat, effect: &Effect, target: Option<Target>) {
        match (effect, target) {
            (
                Effect::Damage {
                    amount,
                    to: Aim::EnemyMaster,
                },
                _,
            ) => self.master_mut(master.other()).health -= amount,
            (
                Effect::Damage {
                    amount,
                    to: Aim::OwnMaster,
                },
                _,
            ) => self.master_mut(master).health -= amount,
            (Effect::Damage { amount, .. }, Some(Target::Master(seat))) => {
                self.master_mut(seat).health -= amount
            }
            (Effect::Damage { amount, .. }, Some(Target::Bestia(id))) => {
                self.field
                    .entry(id)
                    .and_modify(|bestia| bestia.damage += amount);
            }
            (Effect::GainHealth { amount }, _) => self.master_mut(master).health += amount,
            (Effect::Draw { count }, _) => (0..*count).for_each(|_| self.draw(master)),
            (Effect::Pump { attack, health, .. }, Some(Target::Bestia(id))) => {
                self.field.entry(id).and_modify(|bestia| {
                    bestia.attack_bonus += attack;
                    bestia.health_bonus += health;
                });
            }
            (Effect::Destroy { .. }, Some(Target::Bestia(id) | Target::Fixture(id))) => {
                self.bury(rules, id)
            }
            (Effect::Exhaust { .. }, Some(Target::Bestia(id))) => {
                self.field
                    .entry(id)
                    .and_modify(|bestia| bestia.exhausted = true);
            }
            (Effect::Dispel, Some(Target::Spell(id))) => self.dispel(id),
            (Effect::ReshuffleGrave, _) => self.reshuffle_grave(master),
            _ => {}
        }
    }

    /// Only counts and records the shuffle. The new deck order is the owner's secret: it is
    /// committed to outside the kernel.
    fn reshuffle_grave(&mut self, seat: Seat) {
        let master = self.master_mut(seat);
        let returned = std::mem::take(&mut master.grave);
        master.deck_size += returned.len() as u32;
        master.reshuffles.push(Reshuffle {
            drawn_before: master.drawn,
            returned,
            whole_deck: false,
        });
    }

    fn dispel(&mut self, id: crate::state::SpellId) {
        if let Some(index) = self.chain.iter().position(|spell| spell.id == id) {
            let Spell { master, card, .. } = self.chain.remove(index);
            self.master_mut(master).grave.push(card);
        }
    }

    /// Moves a card from the field to its master's grave and lets its died effects happen.
    pub(crate) fn bury(&mut self, rules: &RuleSet, id: FieldId) {
        let Some(buried) = self.field.remove(&id) else {
            return;
        };
        self.master_mut(buried.master).grave.push(buried.card);
        if let Some(CardKind::Bestia { died, .. }) = rules.card(buried.card).map(|card| &card.kind)
        {
            for effect in died {
                self.apply(rules, buried.master, effect, None);
            }
        }
    }

    /// Buries every Bestia without health left, then decides the match if a master has lost.
    pub(crate) fn settle(&mut self, rules: &RuleSet) {
        loop {
            let dead: Vec<FieldId> = self
                .field
                .keys()
                .copied()
                .filter(|&id| self.is_bestia(rules, id) && self.health_left(rules, id) <= 0)
                .collect();
            if dead.is_empty() {
                break;
            }
            for id in dead {
                self.bury(rules, id);
            }
        }
        let has_lost = |seat| {
            let master = self.master(seat);
            master.health <= 0 || master.drew_from_empty_deck
        };
        self.outcome = match (has_lost(Seat::First), has_lost(Seat::Second)) {
            (true, true) => Some(Outcome::Draw),
            (true, false) => Some(Outcome::Won(Seat::Second)),
            (false, true) => Some(Outcome::Won(Seat::First)),
            (false, false) => None,
        };
    }

    pub(crate) fn is_bestia(&self, rules: &RuleSet, id: FieldId) -> bool {
        self.field
            .get(&id)
            .and_then(|on_field| rules.card(on_field.card))
            .is_some_and(|card| card.is_bestia())
    }

    fn is_fixture(&self, rules: &RuleSet, id: FieldId) -> bool {
        self.field
            .get(&id)
            .and_then(|on_field| rules.card(on_field.card))
            .is_some_and(|card| card.is_fixture())
    }

    /// True if the Bestia's card has the keyword, or a Relic or Sigil grants it.
    pub(crate) fn has_keyword(&self, rules: &RuleSet, id: FieldId, keyword: Keyword) -> bool {
        let Some(on_field) = self.field.get(&id) else {
            return false;
        };
        let Some(card) = rules.card(on_field.card).filter(|card| card.is_bestia()) else {
            return false;
        };
        let is_granted = |lasting: &Lasting| matches!(lasting, Lasting::Grant { keyword: k, .. } if *k == keyword);
        card.has_keyword(keyword) || self.lasting_for(rules, on_field.master).any(is_granted)
    }

    /// The lasting effects of all Relics and Sigils that reach the Bestias of `seat`.
    fn lasting_for<'a>(
        &'a self,
        rules: &'a RuleSet,
        seat: Seat,
    ) -> impl Iterator<Item = &'a Lasting> + 'a {
        self.field.values().flat_map(move |fixture| {
            let lasting = rules
                .card(fixture.card)
                .map_or(&[][..], |card| card.lasting());
            lasting.iter().filter(move |lasting| {
                let (Lasting::Boost { to, .. } | Lasting::Grant { to, .. }) = **lasting;
                match to {
                    Side::All => true,
                    Side::Own => fixture.master == seat,
                    Side::Enemy => fixture.master != seat,
                }
            })
        })
    }

    /// Attack of a Bestia on the field with its bonus, 0 for anything else.
    pub(crate) fn attack_of(&self, rules: &RuleSet, id: FieldId) -> i32 {
        self.bestia_numbers(rules, id)
            .map_or(0, |(attack, _)| attack)
    }

    pub(crate) fn health_left(&self, rules: &RuleSet, id: FieldId) -> i32 {
        self.bestia_numbers(rules, id)
            .map_or(0, |(_, health_left)| health_left)
    }

    /// Attack and health left of a Bestia on the field, with everything that changes them
    /// right now. `None` for any other card.
    pub fn bestia_numbers(&self, rules: &RuleSet, id: FieldId) -> Option<(i32, i32)> {
        let on_field = self.field.get(&id)?;
        let CardKind::Bestia { attack, health, .. } = rules.card(on_field.card)?.kind else {
            return None;
        };
        let (mut attack, mut health) = (
            attack + on_field.attack_bonus,
            health + on_field.health_bonus,
        );
        for lasting in self.lasting_for(rules, on_field.master) {
            if let Lasting::Boost {
                attack: more_attack,
                health: more_health,
                ..
            } = *lasting
            {
                attack += more_attack;
                health += more_health;
            }
        }
        Some((attack, health - on_field.damage))
    }
}
