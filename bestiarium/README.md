# Bestiarium engine

Rules engine of the Bestiarium card game, a spike. The design is in the docs:
[Bestiarium](https://docs.bestia-game.net/docs/mechanics/ideas/bestiarium/).

The crate is pure logic without I/O. It is not part of the Gradle build and needs a Rust toolchain
([rustup](https://rustup.rs)). Only `jvm/` is a Gradle module.

```bash
cargo test --workspace
```

```bash
cargo clippy --workspace --all-targets
```

## Play it in the browser

`web/` wraps the engine as a WebAssembly module and has a small page: you against a simple
opponent. Every move goes through the signed log and through the referee.

```bash
./web/build.sh
```

```bash
python3 -m http.server 8377 --bind 127.0.0.1 --directory web/www
```

Then open <http://localhost:8377>. The page has no rules of its own: the module tells it which
cards and Bestias can be clicked. Mana is paid for you: invoking a card exhausts the wellsprings
it needs.

A referee with a clock gets every entry, as the game server would. Each master has 2 minutes and
gets 10 seconds per message. If your time runs out, you lose.

## What is where

| Path | Content |
|---|---|
| `src/kernel.rs`, `battle.rs`, `effect.rs` | `step(rules, state, seat, action)`: the next state, or why the action is illegal |
| `src/state.rs`, `action.rs` | The public state of a match and the moves of a master |
| `src/card.rs`, `element.rs`, `rules.rs` | The card language and a rule set read from JSON |
| `src/commit/` | Shuffle, Merkle commitment of a deck order, hash chain |
| `src/transcript/` | Signed messages of a match, the log both masters keep, the referee and its clock |
| `src/text.rs` | The rules text of a card, built from its data |
| `src/bot.rs` | A simple opponent |
| `web/` | The WebAssembly module with a JSON interface, and the demo page in `web/www/` |
| `referee/` | The referee as a WebAssembly module for the game server |
| `abi/` | The three exported functions every module uses for its JSON call |
| `jvm/` | Gradle module that runs a module on the JVM |
| `rules/first-hunt.json` | The first card set |
| `vectors/first-match.json` | A recorded match: actions and the state hash after each one |
| `vectors/first-signed-match.json` | A recorded signed match: setup, beacon and every entry |

## How a match uses the parts

The kernel knows no hidden card. It counts hand and deck, and a card gets a face when its owner
plays it from a deck position. This is why both masters can run the same `step`.

1. Each master shuffles the own deck with `ShuffledDeck::shuffle` and sends only `root()`.
2. To play the card at a deck position, the master sends the action and `reveal(position)`.
   The other master checks `CardReveal::is_under` and then calls `step`.
3. After the match both reveal their secret, and `is_honest_shuffle` checks the committed root.

`tests/first_hunt.rs` plays a whole match this way.

## The signed log

Every message is an `Entry`: signed with Ed25519 and holding the hash of the entry before it. The
first entry holds the hash of the `MatchSetup`. Both masters add each entry to their own `MatchLog`
with `append`, which checks the link, the signature and the content.

| Stage | Message, first seat then second |
|---|---|
| Commit | `Commit`: commitments to the deck list, the secret, the public value and the hash chain |
| Reveal | `RevealPublic`: the public value, after the beacon round |
| Root | `DeckRoot`: the Merkle root of the shuffled deck |
| Play | `Move`: an action, with the card proof if it plays a card from the hand |
| Close | `Close`: the secret and the deck list, which prove every shuffle |

### Shuffling during the match

The `reshuffle_grave` effect puts a master's grave into the deck. The kernel only counts and
records it. The new deck order needs randomness that neither master knew before, so the play stops
for two messages:

1. The opponent sends `ChainLink`: the next link of the hash chain committed to in `Commit`.
2. The owner shuffles with the own secret and this link, and sends `DeckRoot` for the new order.

A card in the hand is named by its draw number in the match. `MasterState::deck_place` turns it
into the shuffle and the position its proof must show. `PrivateDeck` keeps a master's orders, and
`Close` lets the referee rebuild all of them.

A referee gets the entries and calls `judge`. There are four answers:

- `Finished`: the match has a result and both masters closed honestly.
- `Cheated`: a signed entry breaks the rules. That entry is the proof against its signer.
- `Waiting`: the entries are fine and stop early. The named master must send, or loses on time.
- `NotEvidence`: an entry is not signed by its seat or does not link. It proves nothing.

`tests/transcript.rs` shows each case.

## The referee

In Bestia the game server passes the messages between the two masters. It runs a `Referee` per
match and hands every entry to `receive`, with the time it arrived. `judge` is for reading a log
afterwards, the `Referee` is for a match that is still running.

- It checks each entry like a master does, and keeps the accepted entries as evidence.
- It runs a chess clock (`ClockRules`): a master's time runs while the match waits for that
  master. A message in time adds the increment, up to the starting bank.
- `verdict(now)` says `Running` with the awaited master and the deadline, or how the match ended:
  `Finished`, `Cheated` or `TimedOut`. A master who cheats or runs out of time loses.
- The clock also runs at the end. A master who lost the play and does not open the secret loses
  on time, so hiding a dishonest shuffle does not help.
- A master who signs two different entries after the same entry is a cheat (`Fault::TwoEntries`).

The engine reads no clock. The caller hands in the time in milliseconds. `tests/referee.rs` shows
each case.

### The referee module

`referee/` builds the referee as a WebAssembly module, so a server that is not written in Rust
can run it. One module holds many matches, each under an id the server chooses.

```bash
./referee/build.sh
```

The host calls `alloc`, writes a JSON request, calls `call` and reads the JSON answer, as the demo
page does in `web/www/app.js`.

| Request | Answer |
|---|---|
| `{"op": "rules"}` | Name and hash of the rules the module has |
| `{"op": "open", "id", "setup", "beacon", "clock", "now"}` | The status of the new match |
| `{"op": "receive", "id", "entry", "now"}` | The status, and `refused` if the entry was not taken |
| `{"op": "verdict", "id", "now"}` | The status, for example after a deadline has passed |
| `{"op": "close", "id"}` | Forgets the match |

The status holds `verdict`, `result` (set once the match has ended), `entries` and `time_left_ms`.
A request that cannot be answered gives `{"error": "..."}`.

`vectors/first-signed-match.json` is a whole match to test a host with: every entry must be
taken, and the last one must give the recorded outcome.

### On the JVM

`jvm/` is the Gradle module `:bestiarium-jvm`. `BestiariumModule` loads a module with
[Chicory](https://github.com/dylibso/chicory), a WebAssembly interpreter in pure Java, so the
servers need no native library. Its test replays the recorded match:

```bash
./gradlew :bestiarium-jvm:test
```

The test reads the module from `target/`. On a developer's machine it is skipped when the module
was not built, because the Gradle build must not need a Rust toolchain. The `bestiarium` job of
the CI workflow builds the module first and fails if it is missing. No built file is in git.

## The rules of the game

Two masters play against each other. Each brings a deck, and the cards in it are Wellsprings,
Bestias, spells, Relics and Sigils. This is what the engine plays today.

### Terms

The game follows the usual shape of a trading card game. The words are our own.

| Term | Meaning | Common card game word |
|---|---|---|
| Master | One of the two players | Player |
| Health | A master starts with 20 and loses at 0 | Life |
| Wellspring | Card that gives one mana of its element each turn | Land |
| Mana | Pays for cards. Normal mana in a cost is paid with any element | Mana |
| Exhaust / Ready | A card that was used this turn / can be used | Tap / Untap |
| Bestia | Card that stays on the field, attacks and guards | Creature |
| Quick | Spell that can be invoked at any time with the initiative | Instant |
| Ritual | Spell for the own main phase | Sorcery |
| Relic | Object that stays on the field and does not fight | Artifact |
| Sigil | Spell that stays on the field | Enchantment |
| Ability | What a card on the field does when its master pays for it | Activated ability |
| Invoke | Pay for a card and put it on the chain | Cast |
| Deck, Hand, Field, Grave | The zones of a card | Library, Hand, Battlefield, Graveyard |
| Chain | Invoked cards wait here. The last one in happens first | Stack |
| Initiative | The right to act. Two passes in a row move the game on | Priority |
| Dispel | Remove a spell from the chain | Counter |
| Drowsy | A Bestia cannot attack in the turn it entered the field | Summoning sickness |
| Mulligan | Shuffle the start hand back and draw one card fewer | Mulligan |

### How to win

A master starts with 20 health and loses at 0. A master also loses when a card must be drawn and
the deck is empty. If both lose at the same moment, the match is a draw. A master can concede at
any time.

### The deck

- At least 40 cards.
- At most 4 copies of a card. Wellsprings have no limit.
- Both masters start with 7 cards in the hand. The master who begins draws no card in the first
  turn.

### The mulligan

Before the first turn each master looks at the start hand, the master who begins first. A master
keeps the hand, or shuffles it into the deck and draws one card fewer. This can be repeated down
to a hand of one card. The signed log proves the new order like any other shuffle during the
match.

### Mana

A Wellspring on the field is exhausted for 1 mana of its element. A cost names mana of an element
and often "any" mana, which every element pays. Mana that is not spent is lost when the phase
ends. A master plays one Wellspring per turn, and it costs nothing.

### The turn

| Phase | What happens |
|---|---|
| Dawn | The master's cards become ready and stop being drowsy, then the master draws a card |
| First Main | Play one Wellspring per turn, invoke cards |
| Battle: Attack | The master names the attackers |
| Battle: Guard | The other master names the guards |
| Battle: Clash | Attackers and guards deal damage |
| Second Main | Like First Main |
| Dusk | The master discards down to 7 cards. Then damage heals and "this turn" effects end |

### The six kinds of cards

| Kind | When it is played | What it does |
|---|---|---|
| Wellspring | Own main phase, empty chain, once per turn | Stays on the field and gives mana |
| Bestia | Own main phase, empty chain | Stays on the field, attacks and guards |
| Ritual | Own main phase, empty chain | Its effects happen, then it goes to the grave |
| Quick | Whenever the master has the initiative | Like a Ritual, also in the other master's turn |
| Relic | Own main phase, empty chain | Stays on the field. Does not attack or guard |
| Sigil | Own main phase, empty chain | Like a Relic |

A Relic and a Sigil follow the same rules. The difference is in the set: a Relic costs mana of any
element, so every deck can play it. A Sigil costs mana of its element. Damage and spells that aim
at a Bestia cannot hit them. Only a card that names "a Relic or Sigil" removes them.

### Lasting effects

A Relic or Sigil can change the Bestias for as long as it is on the field.

| Lasting effect | What it does |
|---|---|
| Your / Enemy / All Bestias get +A/+H | Changes attack and health. A Bestia with no health left dies |
| Your / Enemy / All Bestias have a keyword | The keyword counts as if it stood on the card |

"Your" and "Enemy" are seen from the master of the Relic or Sigil. The effect ends at once when
the card leaves the field.

### Abilities

A Bestia, Relic or Sigil can have abilities. The card text names the price before a colon, for
example `1 fire, Exhaust: 1 damage to any target.`

- A master uses an ability whenever a Quick could be invoked, also in the other master's turn.
- The price is mana, exhausting the card, or both. An ability that exhausts its card works once
  per turn, and a drowsy Bestia cannot use it. A Relic or Sigil is never drowsy.
- The ability waits on the chain like a spell, and the other master can answer.
- A Dispel cannot stop an ability. It also happens if its card leaves the field first.

### Initiative and the chain

The master with the initiative may act or pass. An invoked card does not happen at once: it waits
on the chain, and the other master gets the initiative to answer with a Quick. When both masters
pass in a row, the newest card on the chain happens. With an empty chain, two passes end the
phase.

A spell names its target when it is invoked. If the target is gone when the spell happens, the
spell does nothing. A Bestia with a `Played` effect may be invoked without a target and then
skips that effect.

### Battle

1. The active master names the attackers. A Bestia can attack if it is ready and not drowsy.
   Attacking exhausts it.
2. The other master names guards. A guard must be ready. One guard stops one attacker, and
   several guards may stop the same attacker.
3. Both masters may invoke Quicks after the attackers and after the guards are named.
4. Clash: an attacker without a guard deals its attack as damage to the other master. An attacker
   with guards and its guards deal damage to each other. Against several guards the attacker
   kills them in the order the defender named them, and the rest of the damage is lost on the
   last guard.

A Bestia dies when its damage reaches its health. Damage stays until Dusk.

### Keywords

| Keyword | Meaning | Common card game word |
|---|---|---|
| Soaring | Only a Bestia with Soaring or Skyguard can guard against it | Flying |
| Skyguard | Can guard against Soaring | Reach |
| Pounce | Deals battle damage first | First strike |
| Overrun | Damage beyond what kills the guards hits the master | Trample |
| Watchful | Attacking does not exhaust it | Vigilance |
| Eager | Is never drowsy | Haste |
| Rooted | Cannot attack | Defender |

### Effects

| Effect on a card | What it does |
|---|---|
| *N* damage to ... | Damage to a Bestia or a master, as the card says |
| Gain *N* health | The card's master gains health, also above 20 |
| Draw | The card's master draws cards |
| Give ... +A/+H this turn | Changes attack and health of a Bestia until Dusk. A minus can kill it |
| Destroy | The Bestia, Relic or Sigil goes to the grave, whatever its health |
| Exhaust | The Bestia becomes exhausted: it cannot attack or guard until its master's next Dawn |
| Dispel | A spell on the chain goes to the grave and never happens |
| Shuffle your grave into your deck | See "Shuffling during the match" |
| Played: ... | Happens when the Bestia enters the field |
| Died: ... | Happens when the Bestia goes from the field to the grave |

No card has a random result, like a coin flip or a random discard. Such cards cause arguments and
little else, so the set stays without them. The only randomness is the order of the decks.

## The cards of First Hunt

Written from `rules/first-hunt.json` by `BLESS=1 cargo test --test readme`. "Any" in a cost is
mana of any element.

<!-- cards:begin -->

### No element

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 61 | Hunter's Horn | Relic | 2 any |  | Your Bestias get +1/+0. |
| 62 | Whetstone | Relic | 1 any |  | 1 any, Exhaust: Give a Bestia +2/+0 this turn. |
| 63 | Ember Idol | Relic | 3 any |  | 2 any, Exhaust: 1 damage to any target. |
| 64 | Shatter | Quick | 2 any |  | Destroy a Relic or Sigil. |

### Water

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 2 | Tide Pool | Wellspring |  |  | Exhaust: 1 water mana. |
| 16 | Puddlehop | Bestia | 1 water | 1 / 2 |  |
| 17 | Shellsnip | Bestia | 1 water, 1 any | 1 / 4 |  |
| 18 | Splashfin | Bestia | 1 water, 2 any | 1 / 1 | Played: Draw a card. |
| 19 | Jellyveil | Bestia | 1 water, 2 any | 2 / 2 | Soaring. |
| 20 | Tuskseal | Bestia | 1 water, 3 any | 3 / 4 |  |
| 21 | Frost Wyvern | Bestia | 2 water, 3 any | 4 / 4 | Soaring. |
| 22 | Leviathan | Bestia | 2 water, 5 any | 6 / 8 | Overrun. |
| 23 | Still Water | Quick | 2 water |  | Dispel a spell on the chain. |
| 24 | Tide Reading | Ritual | 1 water, 2 any |  | Draw 2 cards. |
| 25 | Frost Grip | Quick | 1 water |  | Exhaust a Bestia. |
| 65 | Tidewatch | Sigil | 1 water, 2 any |  | 1 water, 1 any, Exhaust: Draw a card. |
| 72 | Springkeeper | Bestia | 1 water, 1 any | 1 / 3 | 1 water, Exhaust: Exhaust a Bestia. |

### Earth

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 3 | Old Grove | Wellspring |  |  | Exhaust: 1 earth mana. |
| 26 | Sproutling | Bestia | 1 earth | 1 / 1 | Died: Gain 1 health. |
| 27 | Pebblit | Bestia | 1 earth | 0 / 3 | Rooted. |
| 28 | Burrow Boar | Bestia | 1 earth, 1 any | 2 / 2 |  |
| 29 | Conehurler | Bestia | 1 earth, 1 any | 1 / 3 | Skyguard. |
| 30 | Vine Constrictor | Bestia | 1 earth, 2 any | 2 / 3 | Played: Exhaust an enemy Bestia. |
| 31 | Mossback Stag | Bestia | 1 earth, 2 any | 3 / 3 |  |
| 32 | Hill Ogre | Bestia | 1 earth, 3 any | 5 / 3 | Overrun. |
| 33 | Behemoth | Bestia | 2 earth, 5 any | 7 / 7 | Overrun. |
| 34 | Rootsurge | Quick | 1 earth |  | Give a Bestia +3/+3 this turn. |
| 60 | Turning Season | Ritual | 1 earth |  | Shuffle your grave into your deck. Draw a card. |
| 66 | Deep Roots | Sigil | 1 earth, 1 any |  | Your Bestias get +0/+1. |

### Fire

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 1 | Ember Vent | Wellspring |  |  | Exhaust: 1 fire mana. |
| 7 | Cinderpup | Bestia | 1 fire | 1 / 1 | Eager. |
| 8 | Sulphur Imp | Bestia | 1 fire | 1 / 1 | Played: 1 damage to any target. |
| 9 | Salamander | Bestia | 1 fire, 1 any | 2 / 1 | Pounce. |
| 10 | Flamestripe | Bestia | 1 fire, 2 any | 3 / 2 | Eager. |
| 11 | Magmaslug | Bestia | 1 fire, 2 any | 2 / 4 | Died: 2 damage to the enemy master. |
| 12 | Ember Phoenix | Bestia | 2 fire, 3 any | 4 / 3 | Soaring. Eager. |
| 13 | Magma Titan | Bestia | 2 fire, 4 any | 6 / 6 | Overrun. |
| 14 | Cinder Bolt | Quick | 1 fire |  | 2 damage to any target. |
| 15 | Eruption | Ritual | 1 fire, 2 any |  | 5 damage to any target. |
| 67 | Kindled Fury | Sigil | 1 fire, 1 any |  | Your Bestias have Eager. |
| 71 | Emberspitter | Bestia | 1 fire, 1 any | 1 / 2 | Exhaust: 1 damage to any target. |

### Wind

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 4 | Gale Ridge | Wellspring |  |  | Exhaust: 1 wind mana. |
| 35 | Buzzlet | Bestia | 1 wind | 1 / 1 | Soaring. |
| 36 | Scythid | Bestia | 1 wind, 1 any | 2 / 1 | Pounce. |
| 37 | Glimmerwing | Bestia | 1 wind, 1 any | 1 / 2 | Soaring. |
| 38 | Hookbeak | Bestia | 1 wind, 2 any | 2 / 2 | Soaring. |
| 39 | Harpy | Bestia | 1 wind, 2 any | 2 / 1 | Soaring. Pounce. |
| 40 | Storm Heron | Bestia | 1 wind, 3 any | 3 / 3 | Soaring. Watchful. |
| 41 | Stormcaller Roc | Bestia | 2 wind, 4 any | 5 / 5 | Soaring. |
| 42 | Sudden Gust | Quick | 1 wind |  | Exhaust a Bestia. |
| 43 | Tailwind | Quick | 1 wind |  | Give a Bestia +2/+0 this turn. Draw a card. |
| 68 | High Winds | Sigil | 2 wind, 2 any |  | Your Bestias have Soaring. |

### Holy

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 5 | Sun Shrine | Wellspring |  |  | Exhaust: 1 holy mana. |
| 44 | Bloomhare | Bestia | 1 holy | 1 / 1 | Played: Gain 2 health. |
| 45 | Silver Hart | Bestia | 1 holy, 1 any | 2 / 2 | Watchful. |
| 46 | Moonmare | Bestia | 1 holy, 2 any | 2 / 3 | Pounce. Watchful. |
| 47 | Sunmane | Bestia | 1 holy, 3 any | 4 / 4 | Watchful. |
| 48 | Antlered Ancient | Bestia | 2 holy, 4 any | 5 / 6 | Watchful. Played: Gain 4 health. |
| 49 | Morning Prayer | Ritual | 1 holy, 1 any |  | Gain 5 health. |
| 50 | Shielding Light | Quick | 1 holy |  | Give a Bestia +0/+4 this turn. |
| 51 | Sunlance | Quick | 1 holy, 1 any |  | 3 damage to a Bestia. |
| 69 | Sacred Ground | Sigil | 1 holy, 1 any |  | Your Bestias have Watchful. |
| 73 | Shrine Tender | Bestia | 1 holy, 1 any | 1 / 2 | Exhaust: Gain 1 health. |

### Shadow

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 6 | Dusk Hollow | Wellspring |  |  | Exhaust: 1 shadow mana. |
| 52 | Duskstalker | Bestia | 1 shadow | 2 / 1 |  |
| 53 | Baphor | Bestia | 1 shadow, 2 any | 4 / 3 | Played: 2 damage to you. |
| 54 | Fallen Seraph | Bestia | 2 shadow, 3 any | 4 / 4 | Soaring. |
| 55 | Doom Master of Doom | Bestia | 2 shadow, 5 any | 7 / 6 | Played: Destroy an enemy Bestia. |
| 56 | Snuff Out | Quick | 2 shadow, 1 any |  | Destroy a Bestia. |
| 57 | Blood Tithe | Ritual | 1 shadow, 1 any |  | 2 damage to the enemy master. Gain 2 health. |
| 58 | Wither | Quick | 1 shadow |  | Give a Bestia -2/-2 this turn. |
| 59 | Dark Bargain | Ritual | 1 shadow |  | Draw 2 cards. 2 damage to you. |
| 70 | Creeping Dread | Sigil | 2 shadow, 2 any |  | Enemy Bestias get -1/-1. |

<!-- cards:end -->

## The card format

A card is data. The effects come from a fixed list: `damage`, `gain_health`, `draw`, `pump`,
`destroy`, `exhaust`, `dispel`, `reshuffle_grave`. The lasting effects of a Relic or Sigil are
`boost` and `grant`. An ability has a `cost`, an `exhaust` flag and `effects`.

```json
{"id": 8, "name": "Sulphur Imp", "kind": "bestia", "cost": {"fire": 1}, "attack": 1, "health": 1,
 "played": [{"damage": {"amount": 1, "to": "any"}}]}
```

A new card takes the next id at the end of the file. The SHA-256 of the file is the rules hash, so
any change gives a new rules version. After a change, record the match again:

```bash
BLESS=1 cargo test --test first_hunt --test transcript --test readme
```

## Kept simple on purpose

- A card has at most one chosen target. The target of a `played` effect is chosen when the Bestia
  is invoked, and a `died` effect has no chosen target. So only invoked cards and abilities are on
  the chain.
- A lasting effect only changes Bestias: their numbers or their keywords. It cannot change costs,
  the rules of a turn or the masters.
- Several guards share the attacker's damage in the order the defender named them.
- There is no window to act between the damage of the clash and the Second Main phase.

## Not built yet

- A referee for masters who play without a server between them: they would hand in their logs
  afterwards, and the other master needs a time window to answer with a longer one.
- The check that a master owns the cards of the deck, and that the beacon value is the real one.
- The game server's side: `:bestiarium-jvm` can run the referee, but no server uses it yet. There
  are no card game messages, and the built module is not shipped with a server.
- A binding for Godot.
