//! The Godot client draws card faces from a catalog written from the rules file, so it cannot
//! fall behind the rules the server deals. Write it again with `BLESS=1 cargo test --test catalog`.

use bestiarium::card::{CardDef, CardKind};
use bestiarium::element::{Element, Mana};
use bestiarium::rules::RuleSet;
use bestiarium::text::{card_cost_text, rules_text};
use bestiarium::transcript::Bytes;
use serde::Serialize;

const CATALOG_PATH: &str = concat!(
    env!("CARGO_MANIFEST_DIR"),
    "/../../../clients/godot/src/Game/Cards/first_hunt_cards.json"
);

#[derive(Serialize)]
struct CatalogCard<'a> {
    id: u32,
    name: &'a str,
    kind: &'static str,
    /// The element that tints the frame. Cards of no element are "normal".
    element: Element,
    cost: &'a Mana,
    x: bool,
    cost_text: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    attack: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    health: Option<i32>,
    text: String,
}

#[test]
fn the_client_catalog_holds_every_card_with_its_rules_text() {
    let rules = RuleSet::from_json(include_bytes!("../../../rules/first-hunt.json")).unwrap();
    let catalog = catalog(&rules);
    if std::env::var_os("BLESS").is_some() {
        std::fs::write(CATALOG_PATH, &catalog).unwrap();
        return;
    }
    let written = std::fs::read_to_string(CATALOG_PATH).unwrap_or_default();
    assert!(written == catalog, "the rules changed: bless the catalog");
}

/// One card per line, so a changed card is one changed line.
fn catalog(rules: &RuleSet) -> String {
    let name = serde_json::to_string(&rules.name).unwrap();
    let hash = serde_json::to_string(&Bytes(rules.hash())).unwrap();
    let cards: Vec<String> = rules
        .cards()
        .map(|card| serde_json::to_string(&catalog_card(card)).unwrap())
        .collect();
    format!(
        "{{\n\"name\": {name},\n\"hash\": {hash},\n\"cards\": [\n{}\n]\n}}\n",
        cards.join(",\n")
    )
}

fn catalog_card(card: &CardDef) -> CatalogCard<'_> {
    let (kind, numbers) = match card.kind {
        CardKind::Wellspring { .. } => ("wellspring", None),
        CardKind::Bestia { attack, health, .. } => ("bestia", Some((attack, health))),
        CardKind::Quick { .. } => ("quick", None),
        CardKind::Ritual { .. } => ("ritual", None),
        CardKind::Relic { .. } => ("relic", None),
        CardKind::Sigil { .. } => ("sigil", None),
    };
    CatalogCard {
        id: card.id.0,
        name: &card.name,
        kind,
        element: card.element().unwrap_or(Element::Normal),
        cost: &card.cost,
        x: card.x,
        cost_text: card_cost_text(card),
        attack: numbers.map(|(attack, _)| attack),
        health: numbers.map(|(_, health)| health),
        text: rules_text(card),
    }
}
