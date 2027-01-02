"""Run with: cd tools/client && python3 -m unittest"""
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import generate_sounds as gs


def sound(**fields) -> gs.Sound:
    return gs.Sound(**{"id": "rain", "file": "Game/rain", "prompt": "Rain", "seconds": 2, **fields})


class CatalogTest(unittest.TestCase):
    def test_the_real_catalog_loads(self):
        self.assertTrue(gs.load_catalog())

    def test_bad_entries_are_refused(self):
        for fields in ({"id": "../rain"}, {"prompt": " "}, {"seconds": 31}, {"influence": 2}):
            with self.subTest(fields), self.assertRaises(ValueError):
                sound(**fields)

    def test_an_id_used_twice_is_refused(self):
        with tempfile.TemporaryDirectory() as folder:
            catalog = Path(folder) / "sounds.yml"
            catalog.write_text("- &a {id: rain, file: a, prompt: Rain, seconds: 2}\n- *a\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                gs.load_catalog(catalog)

    def test_an_unknown_id_is_refused(self):
        with self.assertRaises(ValueError):
            gs.select([sound()], "rain,snow")

    def test_a_sound_converted_to_ogg_is_in_the_client(self):
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(gs, "CLIENT_SRC", Path(folder)):
            self.assertFalse(sound(file="rain").is_in_client())
            (Path(folder) / "rain.ogg").touch()
            self.assertTrue(sound(file="rain").is_in_client())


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
