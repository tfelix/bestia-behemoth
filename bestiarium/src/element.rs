use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// The base elements of Bestia. A Wellspring gives mana of its element.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Element {
    /// As a cost: mana of any element pays for it.
    Normal,
    Water,
    Earth,
    Fire,
    Wind,
    Poison,
    Holy,
    Shadow,
    Ghost,
    Undead,
}

/// Mana per element: a cost to pay, or the mana a master holds.
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(transparent)]
pub struct Mana(BTreeMap<Element, u32>);

impl Mana {
    pub fn of(amounts: &[(Element, u32)]) -> Self {
        Mana(amounts.iter().copied().collect())
    }

    pub fn amount(&self, element: Element) -> u32 {
        self.0.get(&element).copied().unwrap_or(0)
    }

    pub fn total(&self) -> u32 {
        self.0.values().sum()
    }

    pub fn is_empty(&self) -> bool {
        self.0.values().all(|&amount| amount == 0)
    }

    pub fn iter(&self) -> impl Iterator<Item = (Element, u32)> {
        self.0.iter().map(|(&element, &amount)| (element, amount))
    }

    pub fn add(&mut self, element: Element, amount: u32) {
        *self.0.entry(element).or_default() += amount;
    }

    pub fn clear(&mut self) {
        self.0.clear();
    }

    /// The pool left after paying `cost`, or `None` if the pool cannot pay it.
    /// Normal mana in the cost is paid last, from what is left, in element order.
    pub fn after_paying(&self, cost: &Mana) -> Option<Mana> {
        let mut left = self.clone();
        for (&element, &due) in cost.0.iter().filter(|(e, _)| **e != Element::Normal) {
            let held = left.0.entry(element).or_default();
            *held = held.checked_sub(due)?;
        }
        let mut due = cost.amount(Element::Normal);
        for held in left.0.values_mut() {
            let paid = due.min(*held);
            *held -= paid;
            due -= paid;
        }
        left.0.retain(|_, amount| *amount > 0);
        (due == 0).then_some(left)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use Element::*;

    #[test]
    fn element_mana_must_match_the_element() {
        let pool = Mana::of(&[(Water, 3)]);
        assert_eq!(pool.after_paying(&Mana::of(&[(Fire, 1)])), None);
    }

    #[test]
    fn normal_mana_is_paid_with_any_element_after_the_exact_ones() {
        let pool = Mana::of(&[(Fire, 2), (Water, 1)]);
        let cost = Mana::of(&[(Fire, 1), (Normal, 1)]);
        assert_eq!(pool.after_paying(&cost), Some(Mana::of(&[(Fire, 1)])));
    }

    #[test]
    fn a_pool_that_is_too_small_cannot_pay() {
        let pool = Mana::of(&[(Fire, 1)]);
        assert_eq!(pool.after_paying(&Mana::of(&[(Normal, 2)])), None);
    }
}
