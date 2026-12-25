use sha2::{Digest as _, Sha256};

pub type Digest = [u8; 32];

/// SHA-256 over a tag and length-prefixed parts, so that two uses of the hash can never collide.
pub(crate) fn tagged(tag: &str, parts: &[&[u8]]) -> Digest {
    let mut hasher = Sha256::new();
    for part in [tag.as_bytes()].iter().chain(parts) {
        hasher.update((part.len() as u64).to_be_bytes());
        hasher.update(part);
    }
    hasher.finalize().into()
}

/// Binds a master to `value` without showing it. The master opens it later with value and salt.
pub fn commitment(value: &[u8], salt: &Digest) -> Digest {
    tagged("bestiarium/commitment", &[value, salt])
}

/// A commitment to a value that is random itself and so needs no salt.
pub fn seal(random_value: &Digest) -> Digest {
    tagged("bestiarium/seal", &[random_value])
}

/// A master's supply of random values for events during the match. The master commits to
/// [`end`](Self::end) before the match and then reveals the links backwards, one per event.
/// A revealed link is random to the opponent, and the master could not choose it any more.
pub struct HashChain {
    /// The links not revealed yet, the next one last. All are kept, because finding one anew means
    /// hashing from the start.
    links: Vec<Digest>,
    end: Digest,
}

impl HashChain {
    pub fn new(start: Digest, length: u32) -> Self {
        let mut links = Vec::with_capacity(length as usize);
        let end = (0..length).fold(start, |link, _| {
            links.push(link);
            chain_step(&link)
        });
        HashChain { links, end }
    }

    /// The last link that is public: the committed end, and later the newest revealed link.
    pub fn end(&self) -> Digest {
        self.end
    }

    /// The next link to reveal, or `None` when the chain is used up.
    pub fn reveal_next(&mut self) -> Option<Digest> {
        self.end = self.links.pop()?;
        Some(self.end)
    }
}

pub fn is_next_chain_link(revealed: &Digest, last_known: &Digest) -> bool {
    chain_step(revealed) == *last_known
}

fn chain_step(link: &Digest) -> Digest {
    tagged("bestiarium/chain", &[link])
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_commitment_opens_only_with_its_value_and_salt() {
        let committed = commitment(b"deck", &[1; 32]);
        assert_eq!(committed, commitment(b"deck", &[1; 32]));
        assert_ne!(committed, commitment(b"other", &[1; 32]));
        assert_ne!(committed, commitment(b"deck", &[2; 32]));
    }

    #[test]
    fn part_borders_change_the_hash() {
        assert_ne!(tagged("t", &[b"ab", b"c"]), tagged("t", &[b"a", b"bc"]));
    }

    #[test]
    fn chain_links_are_revealed_backwards_until_the_chain_is_used_up() {
        let mut chain = HashChain::new([7; 32], 2);
        let end = chain.end();
        let first = chain.reveal_next().unwrap();
        let second = chain.reveal_next().unwrap();
        assert!(is_next_chain_link(&first, &end));
        assert!(is_next_chain_link(&second, &first));
        assert!(!is_next_chain_link(&second, &end));
        assert_eq!(second, [7; 32]);
        assert_eq!(chain.reveal_next(), None);
    }
}
