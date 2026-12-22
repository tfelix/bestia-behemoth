import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import raw_assets


class RawAssetsRootTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.workspace = Path(temp.name).resolve()
        self.checkout = self.workspace / "game"
        self.checkout.mkdir()
        env = mock.patch.dict(os.environ)
        env.start()
        self.addCleanup(env.stop)
        os.environ.pop(raw_assets.ROOT_ENV, None)

    def git(self, *args):
        identity = ["-c", "user.name=test", "-c", "user.email=test@example.invalid"]
        subprocess.run(["git", *identity, "-C", str(self.checkout), *args], check=True, capture_output=True)

    def test_env_variable_wins(self):
        os.environ[raw_assets.ROOT_ENV] = str(self.workspace / "elsewhere")
        self.assertEqual(self.workspace / "elsewhere", raw_assets.raw_assets_root(self.checkout))

    def test_main_checkout_and_worktree_share_one_folder(self):
        self.git("init")
        self.git("commit", "--allow-empty", "-m", "first")
        worktree = self.checkout / "worktrees" / "feature"
        self.git("worktree", "add", str(worktree))

        expected = self.workspace / "bestia-assets"
        self.assertEqual(expected, raw_assets.raw_assets_root(self.checkout).resolve())
        self.assertEqual(expected, raw_assets.raw_assets_root(worktree).resolve())

    def test_without_git_it_is_beside_the_repo_root(self):
        with mock.patch("raw_assets.subprocess.run", side_effect=FileNotFoundError):
            self.assertEqual(self.workspace / "bestia-assets", raw_assets.raw_assets_root(self.checkout))


if __name__ == "__main__":
    unittest.main()
