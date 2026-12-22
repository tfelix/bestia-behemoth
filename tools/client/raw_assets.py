"""Where the raw art lives: the bestia-assets repository, by default beside the main checkout."""
import os
import subprocess
from pathlib import Path

ROOT_ENV = "BESTIA_ASSETS"


def raw_assets_root(repo_root: Path) -> Path:
    override = os.environ.get(ROOT_ENV)
    if override:
        return Path(override)
    return main_checkout(repo_root).parent / "bestia-assets"


def main_checkout(repo_root: Path) -> Path:
    """The checkout that owns the .git folder, so every worktree shares one raw folder."""
    try:
        git_dir = subprocess.run(
            ["git", "-C", str(repo_root), "rev-parse", "--path-format=absolute", "--git-common-dir"],
            capture_output=True, text=True, check=True,
        ).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return repo_root
    return Path(git_dir).parent
