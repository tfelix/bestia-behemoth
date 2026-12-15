use crate::card::{CardDef, CardId, CardKind, Effect};
use crate::element::Element;
use serde::{Deserialize, Serialize};
use sha2::{Digest as _, Sha256};
use std::collections::BTreeMap;

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Params {
    pub start_health: i32,
    pub start_hand: u32,
    pub max_hand: u32,
    pub min_deck: u32,
    /// Wellsprings are not limited.
    pub max_copies: u32,
}

/// One version of the game: its numbers and every card. A match pins one rule set by its hash.
#[derive(Clone, Debug)]
pub struct RuleSet {
    pub name: String,
    pub params: Params,
    cards: BTreeMap<CardId, CardDef>,
    hash: [u8; 32],
}

#[derive(Debug, PartialEq, Eq)]
pub enum RulesError {
    Malformed(String),
    DuplicateCard(CardId),
    /// The card breaks a limit of the card language, named in the text.
    BadCard(CardId, &'static str),
}

/// One reason why a deck cannot be played.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum DeckProblem {
    TooFewCards {
        cards: u32,
        min: u32,
    },
    /// Wellsprings are never too many.
    TooManyCopies {
        card: CardId,
        copies: u32,
        max: u32,
    },
    UnknownCard {
        card: CardId,
    },
}

#[derive(Deserialize)]
struct RulesFile {
    name: String,
    params: Params,
    cards: Vec<CardDef>,
}

impl RuleSet {
    pub fn from_json(json: &[u8]) -> Result<RuleSet, RulesError> {
        let file: RulesFile =
            serde_json::from_slice(json).map_err(|e| RulesError::Malformed(e.to_string()))?;
        let mut cards = BTreeMap::new();
        for card in file.cards {
            check_card(&card)?;
            let id = card.id;
            if cards.insert(id, card).is_some() {
                return Err(RulesError::DuplicateCard(id));
            }
        }
        Ok(RuleSet {
            name: file.name,
            params: file.params,
            cards,
            hash: Sha256::digest(json).into(),
        })
    }

    /// SHA-256 of the rules file as it was read.
    pub fn hash(&self) -> [u8; 32] {
        self.hash
    }

    pub fn card(&self, id: CardId) -> Option<&CardDef> {
        self.cards.get(&id)
    }

    pub fn cards(&self) -> impl Iterator<Item = &CardDef> {
        self.cards.values()
    }

    pub fn is_legal_deck(&self, deck: &[CardId]) -> bool {
        self.deck_problems(deck).is_empty()
    }

    /// Everything that keeps `deck` from being played, so a deck builder can name it.
    pub fn deck_problems(&self, deck: &[CardId]) -> Vec<DeckProblem> {
        let mut copies: BTreeMap<CardId, u32> = BTreeMap::new();
        for &id in deck {
            *copies.entry(id).or_default() += 1;
        }
        let mut problems = Vec::new();
        if (deck.len() as u64) < u64::from(self.params.min_deck) {
            problems.push(DeckProblem::TooFewCards {
                cards: deck.len() as u32,
                min: self.params.min_deck,
            });
        }
        for (&card, &count) in &copies {
            match self.card(card).map(|def| &def.kind) {
                None => problems.push(DeckProblem::UnknownCard { card }),
                Some(CardKind::Wellspring { .. }) => {}
                Some(_) if count > self.params.max_copies => {
                    problems.push(DeckProblem::TooManyCopies {
                        card,
                        copies: count,
                        max: self.params.max_copies,
                    });
                }
                Some(_) => {}
            }
        }
        problems
    }
}

fn check_card(card: &CardDef) -> Result<(), RulesError> {
    let bad = |reason| Err(RulesError::BadCard(card.id, reason));
    let abilities = card.abilities().iter().map(|ability| &ability.effects[..]);
    for effects in std::iter::once(card.effects()).chain(abilities) {
        if !effects.iter().all(Effect::has_sensible_aim) {
            return bad("an effect aims at something it cannot change");
        }
        let chosen_targets = effects
            .iter()
            .filter_map(Effect::aim)
            .filter(|aim| aim.is_chosen());
        if chosen_targets.count() > 1 {
            return bad("more than one chosen target");
        }
        // A card taken from the middle of the deck waits for its random place until the step
        // ends. A reshuffle before that would put the place into the new deck order.
        if effects.iter().skip(1).any(|e| *e == Effect::ReshuffleGrave) {
            return bad("a reshuffle must be the first effect");
        }
    }
    let stays_on_field = card.is_bestia() || card.is_fixture();
    if card.upkeep.is_some() && !stays_on_field {
        return bad("only a card on the field has an upkeep");
    }
    let uses_x = |effects: &[Effect]| effects.iter().any(Effect::uses_x);
    let died: &[Effect] = match &card.kind {
        CardKind::Bestia { died, .. } => died,
        _ => &[],
    };
    let after_the_invoke = card.abilities().iter().map(|ability| &ability.effects[..]);
    let after_the_invoke = after_the_invoke
        .chain([died])
        .chain(card.upkeep.iter().map(|upkeep| &upkeep.or[..]));
    if (uses_x(card.effects()) && !card.x) || after_the_invoke.into_iter().any(uses_x) {
        return bad("an effect uses an X that nobody paid");
    }
    let aims_at_itself = |effect: &Effect| effect.aim() == Some(crate::card::Aim::Itself);
    if !stays_on_field && card.effects().iter().any(aims_at_itself) {
        return bad("only a card on the field can aim at itself");
    }
    if card
        .abilities()
        .iter()
        .any(|ability| ability.effects.is_empty())
    {
        return bad("an ability must do something");
    }
    match &card.kind {
        CardKind::Wellspring { element } => {
            if *element == Element::Normal || !card.cost.is_empty() {
                return bad("a wellspring has an element and no cost");
            }
        }
        CardKind::Bestia { health, died, .. } => {
            if *health <= 0 {
                return bad("a bestia needs health above 0");
            }
            if died
                .iter()
                .any(|e| !e.has_sensible_aim() || e.aim().is_some_and(|a| a.is_chosen()))
            {
                return bad("a died effect cannot choose a target");
            }
            if card.effects().contains(&Effect::Dispel) {
                return bad("only a quick can dispel");
            }
            // Bestias die together in a clash, after other died effects drew cards.
            if died.contains(&Effect::ReshuffleGrave) {
                return bad("a died effect cannot reshuffle");
            }
        }
        CardKind::Ritual { effects } => {
            if effects.contains(&Effect::Dispel) {
                return bad("only a quick can dispel");
            }
        }
        CardKind::Relic { lasting, abilities } | CardKind::Sigil { lasting, abilities } => {
            if lasting.is_empty() && abilities.is_empty() {
                return bad("a relic or sigil must do something");
            }
        }
        CardKind::Quick { .. } => {}
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rules_with(cards: &str) -> Result<RuleSet, RulesError> {
        let json = format!(
            r#"{{"name": "test",
                "params": {{"start_health": 20, "start_hand": 7, "max_hand": 7, "min_deck": 4, "max_copies": 2}},
                "cards": [{cards}]}}"#
        );
        RuleSet::from_json(json.as_bytes())
    }

    const SPRING: &str =
        r#"{"id": 1, "name": "Ember Spring", "kind": "wellspring", "element": "fire"}"#;
    const PUP: &str = r#"{"id": 2, "name": "Cinderpup", "kind": "bestia", "cost": {"fire": 1},
        "attack": 1, "health": 1, "keywords": ["eager"]}"#;

    #[test]
    fn reads_cards_and_hashes_the_file() {
        let rules = rules_with(&format!("{SPRING}, {PUP}")).unwrap();
        assert!(rules.card(CardId(2)).unwrap().is_bestia());
        assert_ne!(rules.hash(), rules_with(SPRING).unwrap().hash());
    }

    #[test]
    fn rejects_two_cards_with_one_id() {
        assert_eq!(
            rules_with(&format!("{SPRING}, {SPRING}")).unwrap_err(),
            RulesError::DuplicateCard(CardId(1))
        );
    }

    #[test]
    fn rejects_a_card_with_two_chosen_targets() {
        let bolt = r#"{"id": 3, "name": "Twin Bolt", "kind": "quick", "effects": [
            {"damage": {"amount": 1, "to": "any"}}, {"destroy": {"to": "bestia"}}]}"#;
        assert!(matches!(
            rules_with(bolt),
            Err(RulesError::BadCard(CardId(3), _))
        ));
    }

    #[test]
    fn rejects_a_reshuffle_after_another_effect_or_on_death() {
        let late = r#"{"id": 5, "name": "Late Season", "kind": "ritual", "effects": [
            {"draw": {"count": 1}}, "reshuffle_grave"]}"#;
        let dying = r#"{"id": 6, "name": "Compost", "kind": "bestia", "attack": 1, "health": 1,
            "died": ["reshuffle_grave"]}"#;
        for card in [late, dying] {
            assert!(matches!(rules_with(card), Err(RulesError::BadCard(_, _))));
        }
    }

    #[test]
    fn rejects_a_died_effect_that_needs_a_choice() {
        let ghost = r#"{"id": 4, "name": "Grudge", "kind": "bestia", "attack": 1, "health": 1,
            "died": [{"damage": {"amount": 1, "to": "any"}}]}"#;
        assert!(matches!(
            rules_with(ghost),
            Err(RulesError::BadCard(CardId(4), _))
        ));
    }

    #[test]
    fn a_deck_needs_the_minimum_size_and_respects_the_copy_limit() {
        let rules = rules_with(&format!("{SPRING}, {PUP}")).unwrap();
        let (spring, pup) = (CardId(1), CardId(2));
        assert!(rules.is_legal_deck(&[spring, spring, spring, pup]));
        assert!(!rules.is_legal_deck(&[spring, pup, pup, pup]));
        assert!(!rules.is_legal_deck(&[spring, pup]));
        assert!(!rules.is_legal_deck(&[spring, spring, spring, CardId(99)]));
    }

    #[test]
    fn a_deck_names_each_of_its_problems() {
        let rules = rules_with(&format!("{SPRING}, {PUP}")).unwrap();
        let (spring, pup, unknown) = (CardId(1), CardId(2), CardId(99));
        assert_eq!(rules.deck_problems(&[spring; 30]), vec![]);
        assert_eq!(
            rules.deck_problems(&[pup, pup, pup, unknown]),
            vec![
                DeckProblem::TooManyCopies {
                    card: pup,
                    copies: 3,
                    max: 2
                },
                DeckProblem::UnknownCard { card: unknown },
            ]
        );
        assert_eq!(
            rules.deck_problems(&[spring; 3]),
            vec![DeckProblem::TooFewCards { cards: 3, min: 4 }]
        );
    }
}
