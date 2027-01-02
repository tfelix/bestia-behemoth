#!/usr/bin/env python3
"""Generate candidates for one sound effect with ElevenLabs.

    python3 tools/client/generate_sounds.py axe_chop "Single axe chop into a tree trunk, dry, no music" --seconds 0.5
    python3 tools/client/generate_sounds.py rain "Steady rain on grass, no thunder" --seconds 15 --loop

Needs `pip install elevenlabs` and $ELEVENLABS_API_KEY, from the environment or from .env in the repo root.
"""
import argparse
import math
import os
import re
import sys
import time
from dataclasses import dataclass
from pathlib import Path

from raw_assets import main_checkout, raw_assets_root

REPO_ROOT = Path(__file__).resolve().parents[2]
STAGING = raw_assets_root(REPO_ROOT) / "elevenlabs"

KEY_ENV = "ELEVENLABS_API_KEY"
MODEL = "eleven_text_to_sound_v3"
VARIANTS = 2  # candidates per run; each one costs credits
CREDITS_PER_SECOND = 40  # https://elevenlabs.io/docs/overview/capabilities/sound-effects


@dataclass(frozen=True)
class Sound:
    name: str
    prompt: str
    seconds: float
    loop: bool = False
    influence: float = 0.3

    def __post_init__(self):
        if not re.fullmatch(r"[a-z0-9_]+", self.name):
            raise ValueError(f"the name {self.name!r} may only hold a-z, 0-9 and _")
        if not self.prompt.strip():
            raise ValueError("the prompt is empty")
        if not 0.5 <= self.seconds <= 30:
            raise ValueError(f"seconds must be 0.5 to 30, not {self.seconds}")
        if not 0 <= self.influence <= 1:
            raise ValueError(f"influence must be 0 to 1, not {self.influence}")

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
    folder = staging / sound.name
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
    parser.add_argument("name", help="folder of the candidates: a-z, 0-9 and _")
    parser.add_argument("prompt", help="what to hear: source, material, distance, room, and what must not be in it")
    parser.add_argument("--seconds", type=float, required=True, help="0.5 to 30, each second costs credits")
    parser.add_argument("--loop", action="store_true", help="repeats without a seam")
    parser.add_argument("--influence", type=float, default=Sound.influence,
                        help="0 to 1, how closely the sound follows the prompt (default %(default)s)")
    parser.add_argument("--dry-run", action="store_true", help="show the cost only, no API call")
    arguments = parser.parse_args()

    try:
        sound = Sound(arguments.name, arguments.prompt, arguments.seconds, arguments.loop, arguments.influence)
    except ValueError as error:
        parser.error(str(error))

    print(f"{VARIANTS} candidates, about {sound.credits} credits.")
    if arguments.dry_run:
        return
    if not STAGING.parent.is_dir():
        sys.exit(f"No bestia-assets repository at {STAGING.parent}. Set BESTIA_ASSETS to its folder.")

    try:
        from elevenlabs import ElevenLabs
        from elevenlabs.core.api_error import ApiError
    except ImportError as error:
        sys.exit(f"{error}. Install the dependency with: pip install elevenlabs")

    try:
        candidates = generate(ElevenLabs(api_key=api_key()), sound, time.strftime("%Y%m%d-%H%M%S"))
    except ApiError as error:
        sys.exit(f"ElevenLabs answered {error.status_code}: {error.body}")
    for candidate in candidates:
        print(f"  {candidate}")


if __name__ == "__main__":
    main()
