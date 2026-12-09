# Bestiarium engine

Rules engine of the Bestiarium card game, a spike. The design is in the docs:
[Bestiarium](https://docs.bestia-game.net/docs/mechanics/ideas/bestiarium/).

The crate is pure logic without I/O. It is not part of the Gradle build and needs a Rust toolchain
([rustup](https://rustup.rs)).

```bash
cargo test --workspace
```

```bash
cargo clippy --workspace --all-targets
```

## Play it in the browser

`web/` wraps the engine as a WebAssembly module and has a small page: you against a simple
opponent. Every move goes through the signed log, and at the end the referee reads the whole log.

```bash
./web/build.sh
```

```bash
python3 -m http.server 8377 --bind 127.0.0.1 --directory web/www
```

Then open <http://localhost:8377>. The page has no rules of its own: the module tells it which
cards and Bestias can be clicked. Mana is paid for you: invoking a card exhausts the wellsprings
it needs.

## What is where

| Path | Content |
|---|---|
| `src/kernel.rs`, `battle.rs`, `effect.rs` | `step(rules, state, seat, action)`: the next state, or why the action is illegal |
| `src/state.rs`, `action.rs` | The public state of a match and the moves of a master |
| `src/card.rs`, `element.rs`, `rules.rs` | The card language and a rule set read from JSON |
| `src/commit/` | Shuffle, Merkle commitment of a deck order, hash chain |
| `src/transcript/` | Signed messages of a match, the log both masters keep, the referee and its clock |
| `src/bot.rs` | A simple opponent |
| `web/` | The WebAssembly module with a JSON interface, and the demo page in `web/www/` |
| `rules/first-hunt.json` | The first card set |
| `vectors/first-match.json` | A recorded match: actions and the state hash after each one |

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

## Cards

A card is data. The effects come from a fixed list: `damage`, `gain_health`, `draw`, `pump`,
`destroy`, `exhaust`, `dispel`.

```json
{"id": 8, "name": "Sulphur Imp", "kind": "bestia", "cost": {"fire": 1}, "attack": 1, "health": 1,
 "played": [{"damage": {"amount": 1, "to": "any"}}]}
```

A new card takes the next id at the end of the file. The SHA-256 of the file is the rules hash, so
any change gives a new rules version. After a change, record the match again:

```bash
BLESS=1 cargo test --test first_hunt
```

## Kept simple on purpose

- A card has at most one chosen target. The target of a `played` effect is chosen when the Bestia
  is invoked, and a `died` effect has no chosen target. So nothing but invoked cards is on the chain.
- Several guards share the attacker's damage in the order the defender named them.
- There is no window to act between the damage of the clash and the Second Main phase.

## Not built yet

- A referee for masters who play without a server between them: they would hand in their logs
  afterwards, and the other master needs a time window to answer with a longer one.
- The check that a master owns the cards of the deck, and that the beacon value is the real one.
- Other random events, like a coin flip or a random discard. They can use the hash chain in the
  same way as the reshuffle.
- A mulligan, relics and lasting spells, activated abilities.
- Bindings for the JVM and Godot. The browser demo holds both masters in one module: there is no
  network between them yet.

## Terms

The turn follows the usual shape of a trading card game. The words are our own.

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
| Invoke | Pay for a card and put it on the chain | Cast |
| Deck, Hand, Field, Grave | The zones of a card | Library, Hand, Battlefield, Graveyard |
| Chain | Invoked cards wait here. The last one in happens first | Stack |
| Initiative | The right to act. Two passes in a row move the game on | Priority |
| Dispel | Remove a spell from the chain | Counter |
| Drowsy | A Bestia cannot attack in the turn it entered the field | Summoning sickness |

### The turn

| Phase | What happens |
|---|---|
| Dawn | The master's cards become ready, then the master draws a card |
| First Main | Play one Wellspring per turn, invoke cards |
| Battle: Attack | The master names the attackers |
| Battle: Guard | The other master names the guards |
| Battle: Clash | Attackers and guards deal damage |
| Second Main | Like First Main |
| Dusk | Damage heals, the master discards down to 7 cards |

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
