"""Run with: cd tools/client && python3 -m unittest"""
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import generate_sounds as gs


def sound(**fields) -> gs.Sound:
    return gs.Sound(**{"name": "rain", "prompt": "Rain", "seconds": 2, **fields})


class SoundTest(unittest.TestCase):
    def test_bad_values_are_refused(self):
        for fields in ({"name": "../rain"}, {"prompt": " "}, {"seconds": 31}, {"influence": 2}):
            with self.subTest(fields), self.assertRaises(ValueError):
                sound(**fields)


class KeyTest(unittest.TestCase):
    def test_the_key_is_read_from_the_env_file(self):
        with tempfile.TemporaryDirectory() as folder:
            env_file = Path(folder) / ".env"
            self.assertIsNone(gs.key_in(env_file))
            env_file.write_text('OTHER=1\nELEVENLABS_API_KEY="dummy"\n', encoding="utf-8")
            self.assertEqual("dummy", gs.key_in(env_file))


class GenerateTest(unittest.TestCase):
    def test_each_candidate_gets_its_own_file(self):
        client = mock.Mock()
        client.text_to_sound_effects.convert.side_effect = lambda **_: iter([b"ab", b"c"])
        with tempfile.TemporaryDirectory() as folder:
            files = gs.generate(client, sound(loop=True), "stamp", Path(folder))
            self.assertEqual(["stamp_1.mp3", "stamp_2.mp3"], [file.name for file in files])
            self.assertEqual(b"abc", files[1].read_bytes())


if __name__ == "__main__":
    unittest.main()
