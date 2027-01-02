#!/usr/bin/env python3
"""Generate candidates for the client's sound effects with ElevenLabs.

    python3 tools/client/generate_sounds.py                    # list the sounds and the cost, no API call
    python3 tools/client/generate_sounds.py --only rain_loop   # only these ids, comma separated
    python3 tools/client/generate_sounds.py --missing          # all the client does not have yet

Needs `pip install elevenlabs pyyaml` and $ELEVENLABS_API_KEY, from the environment or from .env in the repo root.
The sounds and their prompts are in sounds.yml.
"""
import argparse
import math
import os
import re
import sys
import time
from dataclasses import dataclass
from pathlib import Path

try:
    import yaml
except ImportError as error:
    sys.exit(f"{error}. Install the dependencies with: pip install elevenlabs pyyaml")

from raw_assets import main_checkout, raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
CLIENT_SRC = REPO_ROOT / "clients" / "godot" / "src"
CATALOG = Path(__file__).with_name("sounds.yml")
STAGING = raw_assets_root(REPO_ROOT) / "elevenlabs"

KEY_ENV = "ELEVENLABS_API_KEY"
MODEL = "eleven_text_to_sound_v3"
VARIANTS = 2  # candidates per sound; each one costs credits
CREDITS_PER_SECOND = 40  # https://elevenlabs.io/docs/overview/capabilities/sound-effects
CLIENT_EXTENSIONS = ("ogg", "wav", "mp3")


@dataclass(frozen=True)
class Sound:
    """One entry of sounds.yml, which documents the fields."""
    id: str
    file: str
    prompt: str
    seconds: float
    loop: bool = False
    influence: float = 0.3

    def __post_init__(self):
        if not re.fullmatch(r"[a-z0-9_]+", self.id):
            raise ValueError(f"sound id {self.id!r} may only hold a-z, 0-9 and _")
        if not self.prompt.strip():
            raise ValueError(f"{self.id}: the prompt is empty")
        if not 0.5 <= self.seconds <= 30:
            raise ValueError(f"{self.id}: seconds must be 0.5 to 30, not {self.seconds}")
        if not 0 <= self.influence <= 1:
            raise ValueError(f"{self.id}: influence must be 0 to 1, not {self.influence}")

    @property
    def output_format(self) -> str:
        """ElevenLabs makes loops as MP3 only."""
        return "mp3_44100_128" if self.loop else "wav_48000"

    @property
    def extension(self) -> str:
        return self.output_format.split("_")[0]

    @property
    def credits(self) -> int:
        """The cost of one round."""
        return math.ceil(self.seconds * CREDITS_PER_SECOND) * VARIANTS

    def is_in_client(self) -> bool:
        return any((CLIENT_SRC / f"{self.file}.{extension}").exists() for extension in CLIENT_EXTENSIONS)


def load_catalog(path: Path = CATALOG) -> list[Sound]:
    sounds = [Sound(**entry) for entry in yaml.safe_load(path.read_text(encoding="utf-8"))]
    ids = [sound.id for sound in sounds]
    twice = sorted({id for id in ids if ids.count(id) > 1})
    if twice:
        raise ValueError(f"ids used twice: {', '.join(twice)}")
    return sounds


def select(sounds: list[Sound], only: str) -> list[Sound]:
    ids = {id.strip() for id in only.split(",") if id.strip()}
    unknown = ids - {sound.id for sound in sounds}
    if unknown:
        raise ValueError(f"no sound named {', '.join(sorted(unknown))}")
    return [sound for sound in sounds if sound.id in ids]


def print_catalog(sounds: list[Sound]) -> None:
    for sound in sounds:
        state = "in client" if sound.is_in_client() else "missing"
        kind = "loop" if sound.loop else "one-shot"
        print(f"{sound.id} ({state}, {sound.seconds:g} s {kind}, {sound.credits} credits)")
        print(f"    {sound.prompt.strip()}")
    missing = [sound for sound in sounds if not sound.is_in_client()]
    cost = sum(sound.credits for sound in missing)
    print(f"\n{len(missing)} missing, about {cost} credits for {VARIANTS} candidates each.")


def api_key() -> str:
    """A worktree without a .env uses the one of the main checkout."""
    key = os.environ.get(KEY_ENV)
    for root in (REPO_ROOT, main_checkout(REPO_ROOT)):
        key = key or key_in(root / ".env")
    if not key:
        sys.exit(f"No {KEY_ENV} in the environment or in .env. In the repo root, run: "
                 "npx -y @elevenlabs/cli@latest onboard init")
    return key


def key_in(env_file: Path) -> str | None:
    if not env_file.is_file():
        return None
    for line in env_file.read_text(encoding="utf-8").splitlines():
        name, _, value = line.strip().removeprefix("export ").partition("=")
        if name.strip() == KEY_ENV:
            return value.strip().strip("\"'") or None
    return None


def generate(client, sound: Sound, stamp: str, staging: Path = STAGING) -> list[Path]:
    folder = staging / sound.id
    folder.mkdir(parents=True, exist_ok=True)
    candidates = []
    for variant in range(1, VARIANTS + 1):
        audio = b"".join(client.text_to_sound_effects.convert(
            text=sound.prompt.strip(),
            model_id=MODEL,
            duration_seconds=sound.seconds,
            prompt_influence=sound.influence,
            loop=sound.loop,
            output_format=sound.output_format,
        ))
        candidate = folder / f"{stamp}_{variant}.{sound.extension}"
        candidate.write_bytes(audio)
        candidates.append(candidate)
    return candidates


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    choice = parser.add_mutually_exclusive_group()
    choice.add_argument("--only", metavar="IDS", help="generate these sounds, comma separated")
    choice.add_argument("--missing", action="store_true", help="generate every sound the client does not have")
    arguments = parser.parse_args()

    try:
        sounds = load_catalog()
        if arguments.only is not None:
            selected = select(sounds, arguments.only)
        else:
            selected = [sound for sound in sounds if not sound.is_in_client()]
    except (TypeError, ValueError) as error:
        sys.exit(f"{CATALOG.name}: {error}")

    if arguments.only is None and not arguments.missing:
        print_catalog(sounds)
        return
    if not selected:
        print("Nothing to generate.")
        return
    if not STAGING.parent.is_dir():
        sys.exit(f"No bestia-assets repository at {STAGING.parent}. Set BESTIA_ASSETS to its folder.")

    try:
        from elevenlabs import ElevenLabs
        from elevenlabs.core.api_error import ApiError
    except ImportError as error:
        sys.exit(f"{error}. Install the dependencies with: pip install elevenlabs pyyaml")

    client = ElevenLabs(api_key=api_key())
    stamp = time.strftime("%Y%m%d-%H%M%S")
    print(f"Generating {len(selected)} sounds, about {sum(sound.credits for sound in selected)} credits.")
    for sound in selected:
        try:
            candidates = generate(client, sound, stamp)
        except ApiError as error:
            sys.exit(f"{sound.id}: ElevenLabs answered {error.status_code}: {error.body}")
        for candidate in candidates:
            print(f"  {candidate}")
        print(f"  -> the one you pick goes to clients/godot/src/{sound.file}.{sound.extension}")


if __name__ == "__main__":
    main()
