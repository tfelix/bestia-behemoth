//! What happens when a spell leaves the chain, and what the game cleans up after every action.

use crate::card::{Aim, CardDef, CardId, CardKind, Effect, Keyword, Lasting, Side, chosen_aim};
use crate::rules::RuleSet;
use crate::state::{FieldId, GameState, Outcome, Reshuffle, Seat, Spell, Target};

/// Who deals damage. A Bestia on the field counts with the keywords it has there, any other
/// source with the keywords on its card.
#[derive(Clone, Copy)]
pub(crate) struct Source {
    pub card: CardId,
    pub master: Seat,
    pub on_field: Option<FieldId>,
    /// The X of an invoked card, 0 for anything else.
    pub x: i32,
}

impl GameState {
    /// `source` is the card whose spell or ability does the aiming.
    pub(crate) fn is_legal_target(
        &self,
        rules: &RuleSet,
        chooser: Seat,
        source: &CardDef,
        aim: Aim,
        target: Target,
    ) -> bool {
        let is_open_bestia =
            |id| self.is_bestia(rules, id) && self.can_be_aimed_at(rules, chooser, source, id);
        match (aim, target) {
            (Aim::Any | Aim::Master, Target::Master(_)) => true,
            (Aim::Any | Aim::Bestia, Target::Bestia(id)) => is_open_bestia(id),
            (Aim::OwnBestia, Target::Bestia(id)) => {
                is_open_bestia(id) && self.field[&id].master == chooser
            }
            (Aim::EnemyBestia, Target::Bestia(id)) => {
                is_open_bestia(id) && self.field[&id].master != chooser
            }
            (Aim::Fixture, Target::Fixture(id)) => self.is_fixture(rules, id),
            (Aim::Spell, Target::Spell(id)) => {
                let is_a_card = |spell: &Spell| spell.id == id && spell.ability.is_none();
                self.chain.iter().any(is_a_card)
            }
            _ => false,
        }
    }

    fn can_be_aimed_at(
        &self,
        rules: &RuleSet,
        chooser: Seat,
        source: &CardDef,
        id: FieldId,
    ) -> bool {
        let is_enemy = self
            .field
            .get(&id)
            .is_some_and(|bestia| bestia.master != chooser);
        !self.has_keyword(rules, id, Keyword::Veiled)
            && !(is_enemy && self.has_keyword(rules, id, Keyword::Warded))
            && !self.is_immune_to(rules, id, source)
    }

    pub(crate) fn is_immune_to(&self, rules: &RuleSet, id: FieldId, card: &CardDef) -> bool {
        card.element()
            .is_some_and(|element| self.has_keyword(rules, id, Keyword::Immune(element)))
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
            aim.is_some_and(|aim| self.is_legal_target(rules, spell.master, card, aim, target))
        });
        let lost_its_target = aim.is_some() && target.is_none();

        let mut itself = spell.source;
        if ability.is_some() {
            // The card stays where it is, and the ability happens even if the card is gone.
            if lost_its_target {
                return;
            }
        } else if card.is_bestia() || card.is_fixture() {
            itself = Some(self.put_on_field(card, spell.master));
        } else {
            self.master_mut(spell.master).grave.push(spell.card);
            if lost_its_target {
                return;
            }
        }
        let source = Source {
            card: spell.card,
            master: spell.master,
            on_field: itself,
            x: spell.x as i32,
        };
        // An effect that lost its target finds `None` and does nothing.
        for effect in effects {
            self.apply(rules, source, effect, target);
        }
    }

    pub(crate) fn apply(
        &mut self,
        rules: &RuleSet,
        source: Source,
        effect: &Effect,
        target: Option<Target>,
    ) {
        let master = source.master;
        let target = match effect.aim() {
            Some(Aim::Itself) => source.on_field.and_then(|id| self.as_target(rules, id)),
            _ => target,
        };
        match (effect, target) {
            (Effect::Damage { amount, to }, target) => {
                let hit = match to {
                    Aim::EnemyMaster => Some(Target::Master(master.other())),
                    Aim::OwnMaster => Some(Target::Master(master)),
                    _ => target,
                };
                if let Some(hit) = hit {
                    self.deal_damage(rules, source, hit, amount.value(source.x));
                }
            }
            (Effect::GainHealth { amount }, _) => {
                self.master_mut(master).health += amount.value(source.x)
            }
            (Effect::Draw { count }, _) => {
                (0..count.value(source.x)).for_each(|_| self.draw(master))
            }
            (Effect::Mana { element, amount }, _) => {
                self.master_mut(master).mana.add(*element, *amount)
            }
            (Effect::Pump { attack, health, .. }, Some(Target::Bestia(id))) => {
                self.field.entry(id).and_modify(|bestia| {
                    bestia.attack_bonus += attack;
                    bestia.health_bonus += health;
                });
            }
            (Effect::Destroy { .. }, Some(Target::Bestia(id) | Target::Fixture(id))) => {
                self.destroy(rules, id)
            }
            (Effect::Bury { .. }, Some(Target::Bestia(id) | Target::Fixture(id))) => {
                self.bury(rules, id)
            }
            (Effect::Banish { .. }, Some(Target::Bestia(id) | Target::Fixture(id))) => {
                if let Some(banished) = self.field.remove(&id) {
                    self.leave_battle(id);
                    self.master_mut(banished.master)
                        .banished
                        .push(banished.card);
                }
            }
            (Effect::Regrow { .. }, Some(Target::Bestia(id))) => {
                self.field
                    .entry(id)
                    .and_modify(|bestia| bestia.regrows += 1);
            }
            (Effect::Exhaust { .. }, Some(Target::Bestia(id))) => {
                self.field
                    .entry(id)
                    .and_modify(|bestia| bestia.exhausted = true);
            }
            (Effect::Mill { count, to }, target) => {
                let victim = match (to, target) {
                    (Aim::EnemyMaster, _) => Some(master.other()),
                    (Aim::OwnMaster, _) => Some(master),
                    (_, Some(Target::Master(seat))) => Some(seat),
                    _ => None,
                };
                if let Some(victim) = victim {
                    self.mill(victim, count.value(source.x));
                }
            }
            (Effect::Foresee { count }, _) => {
                let master = self.master_mut(master);
                master.to_arrange = master.to_arrange.max(*count).min(master.deck_size);
            }
            (Effect::Dispel, Some(Target::Spell(id))) => self.dispel(id),
            (Effect::ReshuffleGrave, _) => self.reshuffle_grave(master),
            _ => {}
        }
    }

    /// Damage from `source` to a Bestia or a master. The keywords of the source decide what
    /// else happens.
    pub(crate) fn deal_damage(
        &mut self,
        rules: &RuleSet,
        source: Source,
        target: Target,
        amount: i32,
    ) {
        let Some(card) = rules.card(source.card) else {
            return;
        };
        if amount <= 0 {
            return;
        }
        let source_has = |state: &GameState, keyword| match source.on_field {
            Some(id) if state.field.contains_key(&id) => state.has_keyword(rules, id, keyword),
            _ => card.has_keyword(keyword),
        };
        match target {
            Target::Master(seat) => self.master_mut(seat).health -= amount,
            Target::Bestia(id) if self.is_immune_to(rules, id, card) => return,
            Target::Bestia(id) => {
                let venomed = source_has(self, Keyword::Venom);
                let Some(bestia) = self.field.get_mut(&id) else {
                    return;
                };
                bestia.damage += amount;
                bestia.venomed |= venomed;
            }
            Target::Fixture(_) | Target::Spell(_) => return,
        }
        if source_has(self, Keyword::Leech) {
            self.master_mut(source.master).health += amount;
        }
    }

    /// What "destroy" does to a card on the field.
    fn destroy(&mut self, rules: &RuleSet, id: FieldId) {
        if !self.has_keyword(rules, id, Keyword::Unbreakable) {
            self.die(rules, id);
        }
    }

    /// The card is buried, unless a Regrow saves it.
    fn die(&mut self, rules: &RuleSet, id: FieldId) {
        let Some(bestia) = self.field.get_mut(&id).filter(|bestia| bestia.regrows > 0) else {
            return self.bury(rules, id);
        };
        bestia.regrows -= 1;
        bestia.damage = 0;
        bestia.venomed = false;
        bestia.exhausted = true;
        self.leave_battle(id);
    }

    fn leave_battle(&mut self, id: FieldId) {
        self.battle.attackers.retain(|&attacker| attacker != id);
        // The one behind a fallen pack front fights on alone, against the same guards.
        let behind = self.battle.packs.iter().find(|&(_, &front)| front == id);
        let behind = behind.map(|(&behind, _)| behind);
        let guards = self.battle.guards.remove(&id);
        if let (Some(behind), Some(guards)) = (behind, guards) {
            self.battle.guards.insert(behind, guards);
        }
        self.battle
            .packs
            .retain(|&behind, &mut front| behind != id && front != id);
        for guards in self.battle.guards.values_mut() {
            guards.retain(|&guard| guard != id);
        }
    }

    fn as_target(&self, rules: &RuleSet, id: FieldId) -> Option<Target> {
        if self.is_bestia(rules, id) {
            Some(Target::Bestia(id))
        } else {
            self.is_fixture(rules, id).then_some(Target::Fixture(id))
        }
    }

    /// The cards leave the deck like drawn cards, so each has a draw number. Their owner
    /// shows the faces afterwards. An empty deck ends the milling and costs nothing.
    fn mill(&mut self, seat: Seat, count: i32) {
        let master = self.master_mut(seat);
        for _ in 0..count.min(master.deck_size as i32) {
            master.deck_size -= 1;
            master.to_mill.push(master.drawn);
            master.drawn += 1;
        }
        master.to_arrange = master.to_arrange.min(master.deck_size);
    }

    /// Only counts and records the shuffle. The new deck order is the owner's secret: it is
    /// committed to outside the kernel.
    fn reshuffle_grave(&mut self, seat: Seat) {
        let master = self.master_mut(seat);
        let returned = std::mem::take(&mut master.grave);
        master.forget_arranged_top();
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
        self.leave_battle(id);
        self.master_mut(buried.master).grave.push(buried.card);
        if let Some(CardKind::Bestia { died, .. }) = rules.card(buried.card).map(|card| &card.kind)
        {
            let source = Source {
                card: buried.card,
                master: buried.master,
                on_field: None,
                x: 0,
            };
            for effect in died {
                self.apply(rules, source, effect, None);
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
                .filter(|&id| self.is_dead(rules, id))
                .collect();
            if dead.is_empty() {
                break;
            }
            for id in dead {
                if self.has_health(rules, id) {
                    self.die(rules, id);
                } else {
                    self.bury(rules, id);
                }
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

    /// A Bestia dies without health, or with deadly damage unless it is Unbreakable.
    fn is_dead(&self, rules: &RuleSet, id: FieldId) -> bool {
        let Some((_, health)) = self.bestia_stats(rules, id) else {
            return false;
        };
        let bestia = &self.field[&id];
        let has_deadly_damage = bestia.damage >= health || bestia.venomed;
        health <= 0 || (has_deadly_damage && !self.has_keyword(rules, id, Keyword::Unbreakable))
    }

    fn has_health(&self, rules: &RuleSet, id: FieldId) -> bool {
        self.bestia_stats(rules, id)
            .is_some_and(|(_, health)| health > 0)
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
        self.keywords_of(rules, id).any(|own| own == keyword)
    }

    /// The keywords of a Bestia on the field: those on its card and those granted to it.
    pub(crate) fn keywords_of<'a>(
        &'a self,
        rules: &'a RuleSet,
        id: FieldId,
    ) -> impl Iterator<Item = Keyword> + 'a {
        let bestia = self.field.get(&id).and_then(|on_field| {
            let card = rules.card(on_field.card).filter(|card| card.is_bestia())?;
            Some((card, on_field.master))
        });
        bestia.into_iter().flat_map(move |(card, master)| {
            let granted = self
                .lasting_for(rules, master)
                .filter_map(|lasting| match lasting {
                    Lasting::Grant { keyword, .. } => Some(*keyword),
                    Lasting::Boost { .. } => None,
                });
            card.keywords().chain(granted)
        })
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
        let (attack, health) = self.bestia_stats(rules, id)?;
        Some((attack, health - self.field[&id].damage))
    }

    /// Attack and health of a Bestia on the field before damage.
    fn bestia_stats(&self, rules: &RuleSet, id: FieldId) -> Option<(i32, i32)> {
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
        Some((attack, health))
    }
}
