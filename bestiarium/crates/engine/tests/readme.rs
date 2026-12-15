//! The card list in the README is written from the rules file, so it cannot fall behind.
//! Write it again with `BLESS=1 cargo test --test readme`.

use bestiarium::card::{CardDef, CardKind};
use bestiarium::element::Element;
use bestiarium::rules::RuleSet;
use bestiarium::text::{card_cost_text, rules_text};

const README_PATH: &str = concat!(env!("CARGO_MANIFEST_DIR"), "/../../README.md");
const BEGIN: &str = "<!-- cards:begin -->\n";
const END: &str = "<!-- cards:end -->";

#[test]
fn the_readme_lists_every_card_of_the_set_with_its_rules_text() {
    let rules = RuleSet::from_json(include_bytes!("../../../rules/first-hunt.json")).unwrap();
    let readme = std::fs::read_to_string(README_PATH).unwrap();
    let (before, rest) = readme
        .split_once(BEGIN)
        .expect("the README has a card list");
    let (listed, after) = rest.split_once(END).expect("the card list has an end");

    let cards = card_list(&rules);
    if std::env::var_os("BLESS").is_some() {
        std::fs::write(README_PATH, format!("{before}{BEGIN}{cards}{END}{after}")).unwrap();
        return;
    }
    assert_eq!(listed, cards, "the rules changed: bless the README");
}

/// One table per element, cards by id.
fn card_list(rules: &RuleSet) -> String {
    let mut elements: Vec<Element> = rules.cards().map(element_of).collect();
    elements.sort();
    elements.dedup();

    let mut list = String::new();
    for element in elements {
        let heading = match element {
            Element::Normal => "No element".to_string(),
            element => format!("{element:?}"),
        };
        list += &format!("\n### {heading}\n\n");
        list += "| Id | Card | Kind | Cost | Attack / Health | Text |\n|---|---|---|---|---|---|\n";
        for card in rules.cards().filter(|card| element_of(card) == element) {
            list += &row(card);
        }
    }
    list + "\n"
}

fn row(card: &CardDef) -> String {
    let (kind, numbers) = match card.kind {
        CardKind::Wellspring { .. } => ("Wellspring", String::new()),
        CardKind::Bestia { attack, health, .. } => ("Bestia", format!("{attack} / {health}")),
        CardKind::Quick { .. } => ("Quick", String::new()),
        CardKind::Ritual { .. } => ("Ritual", String::new()),
        CardKind::Relic { .. } => ("Relic", String::new()),
        CardKind::Sigil { .. } => ("Sigil", String::new()),
    };
    let (id, name) = (card.id.0, &card.name);
    let (cost, text) = (card_cost_text(card), rules_text(card));
    format!("| {id} | {name} | {kind} | {cost} | {numbers} | {text} |\n")
}

fn element_of(card: &CardDef) -> Element {
    card.element().unwrap_or(Element::Normal)
}
