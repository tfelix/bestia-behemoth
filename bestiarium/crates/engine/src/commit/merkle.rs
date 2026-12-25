use super::hash::{Digest, tagged};

/// A hash tree with all its nodes, so a path is read and not hashed again. A node without a
/// neighbour moves up unchanged.
pub(super) struct Tree {
    /// From the leaves up to the root.
    levels: Vec<Vec<Digest>>,
}

impl Tree {
    pub fn over(leaves: Vec<Digest>) -> Tree {
        let mut levels = vec![leaves];
        while let Some(level) = levels.last().filter(|level| level.len() > 1) {
            levels.push(parents(level));
        }
        Tree { levels }
    }

    pub fn root(&self) -> Digest {
        let top = self.levels.last().and_then(|level| level.first());
        top.copied()
            .unwrap_or_else(|| tagged("bestiarium/merkle-empty", &[]))
    }

    /// The neighbour hashes from the leaf at `index` up to the root.
    pub fn path(&self, index: usize) -> Vec<Digest> {
        let neighbour_in =
            |(height, level): (usize, &Vec<Digest>)| level.get((index >> height) ^ 1).copied();
        self.levels
            .iter()
            .enumerate()
            .filter_map(neighbour_in)
            .collect()
    }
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
            let tree = Tree::over(leaves.clone());
            for (index, leaf) in leaves.iter().enumerate() {
                assert_eq!(
                    root_from_path(*leaf, index, leaves.len(), &tree.path(index)),
                    Some(tree.root())
                );
            }
        }
    }

    #[test]
    fn a_wrong_leaf_index_or_path_does_not_prove_the_root() {
        let leaves = leaves(7);
        let tree = Tree::over(leaves.clone());
        let (root, path) = (tree.root(), tree.path(2));
        assert_ne!(root_from_path([99; 32], 2, 7, &path), Some(root));
        assert_ne!(root_from_path(leaves[2], 3, 7, &path), Some(root));
        assert_eq!(root_from_path(leaves[2], 2, 7, &path[1..]), None);
        assert_eq!(root_from_path(leaves[2], 7, 7, &path), None);
    }
}
