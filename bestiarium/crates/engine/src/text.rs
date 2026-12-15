//! The English rules text of a card, built from its data. Every client shows the same words, and
//! a card cannot say something else than it does.

use crate::card::{Ability, Aim, Amount, CardDef, CardKind, Effect, Keyword, Lasting, Side};
use crate::element::{Element, Mana};

/// Keywords first, then one sentence per effect.
pub fn rules_text(card: &CardDef) -> String {
    let mut sentences = Vec::new();
    match &card.kind {
        CardKind::Wellspring { element } => {
            sentences.push(format!(
                "Exhaust: 1 {} mana.",
                format!("{element:?}").to_lowercase()
            ));
        }
        CardKind::Bestia {
            keywords,
            played,
            died,
            ..
        } => {
            sentences.extend(
                keywords
                    .iter()
                    .map(|&keyword| format!("{}.", keyword_text(keyword))),
            );
            sentences.extend(
                played
                    .iter()
                    .map(|effect| format!("Played: {}", sentence(effect))),
            );
            sentences.extend(
                died.iter()
                    .map(|effect| format!("Died: {}", sentence(effect))),
            );
        }
        CardKind::Quick { effects } | CardKind::Ritual { effects } => {
            sentences.extend(effects.iter().map(sentence));
        }
        CardKind::Relic { lasting, .. } | CardKind::Sigil { lasting, .. } => {
            sentences.extend(lasting.iter().map(lasting_sentence));
        }
    }
    sentences.extend(card.abilities().iter().map(ability_text));
    if let Some(upkeep) = &card.upkeep {
        let or: Vec<String> = upkeep.or.iter().map(sentence).collect();
        let or = match or.is_empty() {
            true => "Bury this card.".to_string(),
            false => or.join(" "),
        };
        sentences.push(format!("Dawn: Pay {}, or: {or}", cost_text(&upkeep.cost)));
    }
    sentences.join(" ")
}

/// An ability like "1 fire, Exhaust: 1 damage to any target." What stands before the colon is
/// paid to use it.
pub fn ability_text(ability: &Ability) -> String {
    let cost = Some(cost_text(&ability.cost)).filter(|cost| !cost.is_empty());
    let exhaust = ability.exhaust.then(|| "Exhaust".to_string());
    let sacrifice = ability.sacrifice.then(|| "Sacrifice".to_string());
    let price: Vec<String> = cost.into_iter().chain(exhaust).chain(sacrifice).collect();
    let effects: Vec<String> = ability.effects.iter().map(sentence).collect();
    match price.is_empty() {
        true => format!("Free: {}", effects.join(" ")),
        false => format!("{}: {}", price.join(", "), effects.join(" ")),
    }
}

/// The cost of a card, like "X, 1 fire" for a card with X.
pub fn card_cost_text(card: &CardDef) -> String {
    let x = card.x.then(|| "X".to_string());
    let mana = Some(cost_text(&card.cost)).filter(|mana| !mana.is_empty());
    let parts: Vec<String> = x.into_iter().chain(mana).collect();
    parts.join(", ")
}

/// A cost like "1 fire, 2 any". Normal mana is paid with any element.
pub fn cost_text(cost: &Mana) -> String {
    let of_an_element = cost
        .iter()
        .filter(|&(element, _)| element != Element::Normal)
        .map(|(element, amount)| format!("{amount} {}", format!("{element:?}").to_lowercase()));
    let any = cost.amount(Element::Normal);
    let parts: Vec<String> = of_an_element
        .chain((any > 0).then(|| format!("{any} any")))
        .collect();
    parts.join(", ")
}

fn sentence(effect: &Effect) -> String {
    match *effect {
        Effect::Damage { amount, to } => format!("{} damage to {}.", number(amount), aimed_at(to)),
        Effect::GainHealth { amount } => format!("Gain {} health.", number(amount)),
        Effect::Draw {
            count: Amount::Fixed(1),
        } => "Draw a card.".into(),
        Effect::Draw { count } => format!("Draw {} cards.", number(count)),
        Effect::Mana {
            element: Element::Normal,
            amount,
        } => format!("Add {amount} plain mana."),
        Effect::Mana { element, amount } => {
            format!(
                "Add {amount} {} mana.",
                format!("{element:?}").to_lowercase()
            )
        }
        Effect::Pump { attack, health, to } => {
            format!("Give {} {attack:+}/{health:+} this turn.", aimed_at(to))
        }
        Effect::Destroy { to } => format!("Destroy {}.", aimed_at(to)),
        Effect::Bury { to } => format!("Bury {}.", aimed_at(to)),
        Effect::Banish { to } => format!("Banish {}.", aimed_at(to)),
        Effect::Regrow { to } => format!("Regrow {}.", aimed_at(to)),
        Effect::Exhaust { to } => format!("Exhaust {}.", aimed_at(to)),
        Effect::Dispel => "Dispel a spell on the chain.".into(),
        Effect::ReshuffleGrave => "Shuffle your grave into your deck.".into(),
        Effect::Mill { count, to } => {
            let cards = match count {
                Amount::Fixed(1) => "card",
                _ => "cards",
            };
            let whose = match to {
                Aim::OwnMaster => "your deck",
                Aim::EnemyMaster => "the enemy deck",
                _ => "a master's deck",
            };
            format!(
                "The top {} {cards} of {whose} go to the grave.",
                number(count)
            )
        }
        Effect::Foresee { count } => format!("Foresee {count}."),
    }
}

/// A keyword as it stands on a card, like "Flying", "Daunting 2" or "Immune to fire".
pub fn keyword_text(keyword: Keyword) -> String {
    let lower = |element: Element| format!("{element:?}").to_lowercase();
    match keyword {
        Keyword::Daunting(guards) => format!("Daunting {guards}"),
        Keyword::Stride(element) => format!("Stride ({})", lower(element)),
        Keyword::Immune(element) => format!("Immune to {}", lower(element)),
        plain => format!("{plain:?}"),
    }
}

fn number(amount: Amount) -> String {
    match amount {
        Amount::Fixed(number) => number.to_string(),
        Amount::X(_) => "X".to_string(),
    }
}

fn lasting_sentence(lasting: &Lasting) -> String {
    let bestias_of = |side| match side {
        Side::Own => "Your Bestias",
        Side::Enemy => "Enemy Bestias",
        Side::All => "All Bestias",
    };
    match *lasting {
        Lasting::Boost { attack, health, to } => {
            format!("{} get {attack:+}/{health:+}.", bestias_of(to))
        }
        Lasting::Grant { keyword, to } => {
            format!("{} have {}.", bestias_of(to), keyword_text(keyword))
        }
    }
}

fn aimed_at(aim: Aim) -> &'static str {
    match aim {
        Aim::Any => "any target",
        Aim::Bestia => "a Bestia",
        Aim::EnemyBestia => "an enemy Bestia",
        Aim::OwnBestia => "a Bestia of yours",
        Aim::Fixture => "a Relic or Sigil",
        Aim::Master => "a master",
        Aim::Itself => "this card",
        Aim::Spell => "a spell",
        Aim::EnemyMaster => "the enemy master",
        Aim::OwnMaster => "you",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::rules::RuleSet;

    fn text_of(name: &str) -> String {
        let rules = RuleSet::from_json(include_bytes!("../../../rules/first-hunt.json")).unwrap();
        let card = rules.cards().find(|card| card.name == name).unwrap();
        rules_text(card)
    }

    #[test]
    fn a_card_reads_as_keywords_then_effects() {
        assert_eq!(text_of("Ember Vent"), "Exhaust: 1 fire mana.");
        assert_eq!(
            cost_text(&Mana::of(&[(Element::Normal, 2), (Element::Fire, 1)])),
            "1 fire, 2 any"
        );
        assert_eq!(text_of("Sulphur Imp"), "Played: 1 damage to any target.");
        assert_eq!(text_of("Sproutling"), "Died: Gain 1 health.");
        assert_eq!(text_of("Hill Ogre"), "Overrun.");
        assert_eq!(text_of("Wither"), "Give a Bestia -2/-2 this turn.");
        assert_eq!(
            text_of("Turning Season"),
            "Shuffle your grave into your deck. Draw a card."
        );
    }

    #[test]
    fn a_species_card_reads_like_any_other_card() {
        assert_eq!(
            text_of("Lakesong Undine"),
            "1 water, Exhaust: Dispel a spell on the chain."
        );
        assert_eq!(
            text_of("Mire Mother"),
            "Venom. Dawn: Pay 1 shadow, or: 2 damage to you."
        );
        assert_eq!(text_of("Restless Levy"), "1 shadow: Regrow this card.");
        assert_eq!(
            text_of("Drowned Captain"),
            "Pack. Played: The top 3 cards of the enemy deck go to the grave."
        );
    }
}
