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

/// The value a master commits to for `length` random events. The master then reveals the links
/// backwards, one per event, and each is checked with [`is_next_chain_link`].
pub fn hash_chain_end(start: &Digest, length: u32) -> Digest {
    (0..length).fold(*start, |link, _| chain_step(&link))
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
    fn chain_links_are_revealed_backwards() {
        let start = [7; 32];
        let end = hash_chain_end(&start, 3);
        let second_last = hash_chain_end(&start, 2);
        assert!(is_next_chain_link(&second_last, &end));
        assert!(!is_next_chain_link(&start, &end));
    }
}
