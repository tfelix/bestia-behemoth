use super::hash::{Digest, tagged};

/// Root of the hash tree over `leaves`. A node without a neighbour moves up unchanged.
pub(super) fn root(leaves: &[Digest]) -> Digest {
    let mut level = leaves.to_vec();
    while level.len() > 1 {
        level = parents(&level);
    }
    level
        .first()
        .copied()
        .unwrap_or_else(|| tagged("bestiarium/merkle-empty", &[]))
}

/// The neighbour hashes from the leaf at `index` up to the root.
pub(super) fn path(leaves: &[Digest], index: usize) -> Vec<Digest> {
    let mut level = leaves.to_vec();
    let mut index = index;
    let mut path = Vec::new();
    while level.len() > 1 {
        if let Some(neighbour) = level.get(index ^ 1) {
            path.push(*neighbour);
        }
        level = parents(&level);
        index /= 2;
    }
    path
}

/// The root that `leaf` at `index` and its `path` lead to, in a tree of `leaf_count` leaves.
pub(super) fn root_from_path(
    leaf: Digest,
    index: usize,
    leaf_count: usize,
    path: &[Digest],
) -> Option<Digest> {
    if index >= leaf_count {
        return None;
    }
    let (mut node, mut index, mut width) = (leaf, index, leaf_count);
    let mut neighbours = path.iter();
    while width > 1 {
        if index ^ 1 < width {
            let neighbour = neighbours.next()?;
            node = if index % 2 == 0 {
                parent(&node, neighbour)
            } else {
                parent(neighbour, &node)
            };
        }
        index /= 2;
        width = width.div_ceil(2);
    }
    neighbours.next().is_none().then_some(node)
}

fn parents(level: &[Digest]) -> Vec<Digest> {
    level
        .chunks(2)
        .map(|pair| match pair {
            [left, right] => parent(left, right),
            [alone] => *alone,
            _ => unreachable!("chunks of 2"),
        })
        .collect()
}

fn parent(left: &Digest, right: &Digest) -> Digest {
    tagged("bestiarium/merkle-node", &[left, right])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn leaves(count: u8) -> Vec<Digest> {
        (0..count).map(|i| [i; 32]).collect()
    }

    #[test]
    fn every_leaf_of_every_tree_size_proves_the_root() {
        for count in 1..=17 {
            let leaves = leaves(count);
            let root = root(&leaves);
            for (index, leaf) in leaves.iter().enumerate() {
                let path = path(&leaves, index);
                assert_eq!(
                    root_from_path(*leaf, index, leaves.len(), &path),
                    Some(root)
                );
            }
        }
    }

    #[test]
    fn a_wrong_leaf_index_or_path_does_not_prove_the_root() {
        let leaves = leaves(7);
        let root = root(&leaves);
        let path = path(&leaves, 2);
        assert_ne!(root_from_path([99; 32], 2, 7, &path), Some(root));
        assert_ne!(root_from_path(leaves[2], 3, 7, &path), Some(root));
        assert_eq!(root_from_path(leaves[2], 2, 7, &path[1..]), None);
        assert_eq!(root_from_path(leaves[2], 7, 7, &path), None);
    }
}
