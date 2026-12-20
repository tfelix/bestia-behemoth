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

`crates/web/` wraps the engine as a WebAssembly module and has a small page: you against a simple
opponent. Every move goes through the signed log and through the referee.

```bash
./crates/web/build.sh
```

```bash
python3 -m http.server 8377 --bind 127.0.0.1 --directory crates/web/www
```

Then open <http://localhost:8377>. The page has no rules of its own: the module tells it which
cards and Bestias can be clicked. Mana is paid for you: invoking a card exhausts the wellsprings
it needs.

A referee with a clock gets every entry, as the game server would. Each master has 2 minutes and
gets 10 seconds per message. If your time runs out, you lose.

## What is where

| Path | Content |
|---|---|
| `crates/engine/src/kernel.rs`, `battle.rs`, `effect.rs` | `step(rules, state, seat, action)`: the next state, or why the action is illegal |
| `crates/engine/src/state.rs`, `action.rs` | The public state of a match and the moves of a master |
| `crates/engine/src/card.rs`, `element.rs`, `rules.rs` | The card language and a rule set read from JSON |
| `crates/engine/src/commit/` | Shuffle, Merkle commitment of a deck order, hash chain |
| `crates/engine/src/transcript/` | Signed messages of a match, the log both masters keep, the referee and its clock |
| `crates/engine/src/text.rs` | The rules text of a card, built from its data |
| `crates/engine/src/bot.rs` | A simple opponent |
| `crates/engine/src/table.rs` | A dealer for a host both masters trust, and the view each master may see |
| `crates/web/` | The WebAssembly module with a JSON interface, and the demo page in `crates/web/www/` |
| `crates/referee/` | The referee as a WebAssembly module for the game server |
| `crates/table/` | The dealer as a WebAssembly module for the game server |
| `crates/abi/` | The three exported functions every module uses for its JSON call |
| `jvm/` | Gradle module that runs a module on the JVM |
| `rules/first-hunt.json` | The first card set |
| `vectors/first-match.json` | A recorded match: actions and the state hash after each one |
| `vectors/first-signed-match.json` | A recorded signed match: setup, beacon and every entry |

## How a match uses the parts

The kernel knows no hidden card. It counts hand and deck, and a card gets a face when its owner
plays it from a deck position. This is why both masters can run the same `step`.

1. Each master shuffles the own deck with `ShuffledDeck::shuffle` and sends only `root()`.
2. The start hand is the top of that order. Every later card comes from the deck top, from a
   random place in the middle, or from the bottom (see below).
3. To play the card at a deck position, the master sends the action and `reveal(position)`.
   The other master checks `CardReveal::is_under` and then calls `step`.
4. After the match both reveal their secret, and `is_honest_shuffle` checks the committed root.

`crates/engine/tests/first_hunt.rs` plays a whole match this way.

## The signed log

Every message is an `Entry`: signed with Ed25519 and holding the hash of the entry before it. The
first entry holds the hash of the `MatchSetup`. Both masters add each entry to their own `MatchLog`
with `append`, which checks the link, the signature and the content.

| Stage | Message, first seat then second |
|---|---|
| Commit | `Commit`: commitments to the deck list, the secret, the public value and the hash chain |
| Reveal | `RevealPublic`: the public value, after the beacon round |
| Root | `DeckRoot`: the Merkle root of the shuffled deck |
| Play | `Move`: an action, with the card proof if it plays a card from the hand. `ChainLink`: a random value for the other master's picks |
| Close | `Close`: the secret and the deck list, which prove every shuffle |

### Drawing from the middle of the deck

The owner knows the whole deck order, because it follows from the own secret. So the next card
must not come from that order. The deck has three parts:

| Part | Order | Known to |
|---|---|---|
| `deck_top` | Put there by the owner, the next one first | The owner |
| Middle | None: every place not drawn, not on top and not under the deck | Nobody |
| `deck_bottom` | Put there by the owner, the highest first | The owner |

A draw or a mill takes the deck top first. Then it takes a card of the middle: the kernel adds it
to `to_pick` and waits with `Awaiting::Pick` for the opponent. The opponent sends `ChainLink`,
the next link of its hash chain, and the kernel takes it as `Action::Pick`. When the opponent's own
move causes the pick, the link rides on that `Move` instead. The draw at Dawn always needs its own
`ChainLink`: the drawing master's pass ends the turn before, so that pass is the last chance to
act. The link picks the
place among the middle places (`Picks`). The owner cannot know the link before, and the opponent
cannot know the card at the place. Once the middle is empty, the cards come from the bottom.

Foresee looks at the top cards in the same way: the deck top first, then picks from the middle.
The master puts each card on top or under the deck, and those cards keep their order.

A card that reshuffles must do it as its first effect, and no died effect reshuffles. Otherwise a
pick that waits until the step ends would land in the new deck order.

### Shuffling during the match

The `reshuffle_grave` effect puts a master's grave into the deck. The kernel only counts and
records it. A reshuffle also empties the deck top and bottom, so the whole deck is the middle
again. The play stops until the owner shuffles with the own secret and the opponent's public value
and sends `DeckRoot` for the new order. The new order needs no fresh randomness: the owner knows
it, but every card is picked from the middle.

A card in the hand is named by its draw number in the match. `MasterState::deck_place` turns it
into the shuffle and the position its proof must show. `PrivateDeck` keeps a master's orders, and
`Close` lets the referee rebuild all of them.

A referee gets the entries and calls `judge`. There are four answers:

- `Finished`: the match has a result and both masters closed honestly.
- `Cheated`: a signed entry breaks the rules. That entry is the proof against its signer.
- `Waiting`: the entries are fine and stop early. The named master must send, or loses on time.
- `NotEvidence`: an entry is not signed by its seat or does not link. It proves nothing.

`crates/engine/tests/transcript.rs` shows each case.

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

The engine reads no clock. The caller hands in the time in milliseconds. `crates/engine/tests/referee.rs` shows
each case.

### The referee module

`crates/referee/` builds the referee as a WebAssembly module, so a server that is not written in Rust
can run it. One module holds many matches, each under an id the server chooses.

```bash
./crates/referee/build.sh
```

The host calls `alloc`, writes a JSON request, calls `call` and reads the JSON answer, as the demo
page does in `crates/web/www/app.js`.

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

### The table module

`crates/table/` builds the dealer as a WebAssembly module. The game server deals the match: it holds
both decks and secrets, and each master sees only the own hand. A master names a hand card by
its draw number only, and the table puts in the face it dealt.

```bash
./crates/table/build.sh
```

| Request | Answer |
|---|---|
| `{"op": "rules"}` | Name and hash of the rules the module has, and the id of every card |
| `{"op": "check_deck", "deck"}` | `problems`: why the deck cannot be played, empty if it can |
| `{"op": "open", "id", "decks", "seed", "clock", "now"}` | The verdict of the new match, or the `problems` of each deck |
| `{"op": "act", "id", "seat", "action", "now"}` | The verdict, and `refused` if the action was not taken |
| `{"op": "view", "id", "seat", "now"}` | What the master may see, with the moves since the last view |
| `{"op": "verdict", "id", "now"}` | The verdict, for example after a deadline has passed |
| `{"op": "close", "id"}` | Forgets the match |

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
| Bury | Put a card into the grave. Nothing saves it | Destroy, "cannot be regenerated" |
| Banish | Remove a card from the match | Exile |
| Regrow | The next death of the Bestia this turn does not happen | Regenerate |
| Sacrifice | An ability buries its own card as part of the price | Sacrifice |
| Mill | Cards go from the top of a deck to the grave | Mill |
| Foresee | Look at the top cards of the own deck and put each on top or under the deck | Scry |
| Upkeep | A price a card asks for at each Dawn of its master | Upkeep |
| X | A part of a cost that the master chooses | X |
| Pack | Two attackers that fight as one | Band |

### How to win

A master starts with 20 health and loses at 0. A master also loses when a card must be drawn and
the deck is empty. If both lose at the same moment, the match is a draw. A master can concede at
any time.

### The deck

- At least 60 cards.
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

Some cards have **X** in the cost. The master chooses X when invoking the card and pays it with
mana of any element. The card text then uses X as a number. X can be 0.

An effect can also add mana. An ability that only adds mana happens at once: it does not wait on
the chain, and the master can use it while paying for something else.

### Upkeep

A card with an upkeep asks for it at each Dawn of its master, after the draw. The master pays the
mana or does not pay. Without payment the card's "or" effect happens, for example damage to the
own master. A card without an "or" effect is buried when its upkeep is not paid.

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

### Packs

Before naming the attackers, a master can form packs. A pack is two own Bestias, and at least one
of them has the Pack keyword. Both must attack.

- A guard against one of them guards against both. The keywords of the front decide who may
  guard, for example Flying or Daunting.
- Both deal their damage to the guards.
- The attacking master names one of the two as the front. It takes all damage of the guards. If
  it dies before the other one strikes, the other one fights on against the same guards.
- A pack without a guard hits the other master with both.

This is simpler than the banding of other card games: a pack has two members, and the choice of
who takes the damage is made before the guards are named.

### Keywords

| Keyword | Meaning | Common card game word |
|---|---|---|
| Flying | Only a Bestia with Flying or Skyguard can guard against it | Flying |
| Skyguard | Can guard against Flying | Reach |
| Pounce | Deals battle damage first | First strike |
| Overrun | Damage beyond what kills the guards hits the master | Trample |
| Watchful | Attacking does not exhaust it | Vigilance |
| Eager | Is never drowsy | Haste |
| Rooted | Cannot attack | Defender |
| Ambush | The Bestia can be invoked whenever a Quick could be | Flash |
| Venom | Any damage it deals to a Bestia kills that Bestia | Deathtouch |
| Leech | Damage it deals also heals its master by the same amount | Lifelink |
| Warded | The other master's spells and abilities cannot aim at it | Hexproof |
| Veiled | No spell or ability can aim at it | Shroud |
| Unbreakable | Damage and Destroy do not kill it. Bury, Banish and no health left still do | Indestructible |
| Daunting *N* | Can only be guarded by *N* or more guards | Menace (N = 2) |
| Stride (element) | Cannot be guarded if the defender has a Wellspring of that element | Landwalk |
| Immune to (element) | Cards of that element cannot aim at it, damage it or guard against it | Protection |
| Pack | May form a pack with one other attacker, see "Packs" | Banding |

A card has the element of its Wellspring or of the mana in its cost. A card that costs only "any"
mana has no element, so nothing is immune to it.

### Effects

| Effect on a card | What it does |
|---|---|
| *N* damage to ... | Damage to a Bestia or a master, as the card says |
| Gain *N* health | The card's master gains health, also above 20 |
| Draw | The card's master draws cards |
| Give ... +A/+H this turn | Changes attack and health of a Bestia until Dusk. A minus can kill it |
| Destroy | The Bestia, Relic or Sigil goes to the grave, whatever its health |
| Bury | Like Destroy, but Regrow and Unbreakable do not help |
| Banish | The card leaves the match. It is in no grave, and a `Died` effect does not happen |
| Regrow | The next time the Bestia would die this turn, it stays: without damage, exhausted and out of the battle |
| Add *N* mana | The card's master gets mana, until the phase ends |
| The top *N* cards of a deck go to the grave | Mill. An empty deck ends it, and nobody loses by it |
| Foresee *N* | The master looks at the top *N* cards of the own deck and puts each back on top or under the deck, in any order |
| Exhaust | The Bestia becomes exhausted: it cannot attack or guard until its master's next Dawn |
| Dispel | A spell on the chain goes to the grave and never happens |
| Shuffle your grave into your deck | See "Shuffling during the match" |
| Played: ... | Happens when the Bestia enters the field |
| Died: ... | Happens when the Bestia goes from the field to the grave |

Milled cards and a foreseen deck top are cards nobody has seen. The game stops for them: the
owner of a milled card shows its face with the same proof as for a played card, and a master who
foresees sends the new places as numbers. Everyone sees which card went where, only the master
sees the cards.

No card has a random result, like a coin flip or a random discard. Such cards cause arguments and
little else, so the set stays without them. The only randomness is the order of the decks and
which card a master takes from the middle of the own deck.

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
| 281 | Clockwork Scout | Bestia | 1 any | 1 / 1 |  |
| 282 | Straw Dummy | Bestia | 1 any | 0 / 4 | Rooted. |
| 283 | Tin Soldier | Bestia | 1 any | 1 / 1 | Pack. |
| 284 | Scrap Crawler | Bestia | 2 any | 2 / 1 | 2 any: Regrow this card. |
| 285 | Stone Sentry | Bestia | 3 any | 2 / 5 | Rooted. |
| 286 | Wandering Trader | Bestia | 3 any | 2 / 2 | Played: Draw a card. |
| 287 | Sky Skiff | Bestia | 3 any | 2 / 2 | Flying. |
| 288 | Iron Golem | Bestia | 4 any | 4 / 4 |  |
| 289 | Mirror Golem | Bestia | 4 any | 3 / 4 | Veiled. |
| 290 | War Machine | Bestia | 5 any | 5 / 5 | Overrun. |
| 291 | Siege Tower | Bestia | 6 any | 4 / 9 | Skyguard. Rooted. |
| 292 | Ancient Colossus | Bestia | 7 any | 8 / 8 | Dawn: Pay 2 any, or: Bury this card. |
| 293 | Mana Prism | Relic | 2 any |  | Exhaust: Add 1 plain mana. |
| 294 | Wayfinder's Compass | Relic | 1 any |  | 1 any, Exhaust: Foresee 1. |
| 295 | Millwheel | Relic | 2 any |  | 2 any, Exhaust: The top 2 cards of a master's deck go to the grave. |
| 296 | Healing Font | Relic | 2 any |  | 1 any, Exhaust: Gain 1 health. |
| 297 | Bulwark Standard | Relic | 2 any |  | Your Bestias get +0/+1. |
| 298 | Blasting Charge | Relic | 1 any |  | 1 any, Sacrifice: 2 damage to any target. |
| 299 | Scroll Case | Relic | 2 any |  | 2 any, Sacrifice: Draw 2 cards. |
| 300 | Hungry Engine | Relic | 3 any |  | Exhaust: Draw a card. Dawn: Pay 1 any, or: 2 damage to you. |
| 301 | Old Map | Ritual | 1 any |  | Draw a card. Foresee 2. |
| 302 | Crossbow Volley | Ritual | 3 any |  | 3 damage to any target. |
| 303 | Patch Up | Quick | 2 any |  | Regrow a Bestia. Draw a card. |
| 304 | Rockfall | Ritual | X, 1 any |  | X damage to a Bestia. |
| 305 | Blob | Bestia | 1 any | 1 / 2 |  |
| 306 | Fieldrat | Bestia | 1 any | 2 / 1 |  |
| 307 | Moonhop | Bestia | 1 any | 1 / 1 | Skyguard. |
| 313 | Monkling | Bestia | 2 any | 2 / 2 | Ambush. |
| 318 | Smokit | Bestia | 2 any | 1 / 1 | Played: Draw a card. |
| 319 | Tallhorn | Bestia | 3 any | 3 / 3 | Pack. |
| 320 | Ashpelt Wolf | Bestia | 3 any | 3 / 2 | Pounce. Pack. |
| 332 | Cackler | Bestia | 2 any | 2 / 2 | Pounce. |
| 337 | Kobold Scrapper | Bestia | 2 any | 2 / 2 | Pack. |
| 353 | Blob Queen | Bestia | 5 any | 4 / 6 | 2 any: Regrow this card. |
| 382 | Triblob | Bestia | 3 any | 2 / 4 | Pack. |

### Water

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 2 | Tide Pool | Wellspring |  |  | Exhaust: 1 water mana. |
| 16 | Puddlehop | Bestia | 1 water | 1 / 2 |  |
| 17 | Shellsnip | Bestia | 1 water, 1 any | 1 / 4 |  |
| 18 | Splashfin | Bestia | 1 water, 2 any | 1 / 1 | Played: Draw a card. |
| 19 | Jellyveil | Bestia | 1 water, 2 any | 2 / 2 | Flying. |
| 20 | Tuskseal | Bestia | 1 water, 3 any | 3 / 4 |  |
| 21 | Frost Wyvern | Bestia | 2 water, 3 any | 4 / 4 | Flying. |
| 22 | Leviathan | Bestia | 2 water, 5 any | 6 / 8 | Overrun. |
| 23 | Still Water | Quick | 2 water |  | Dispel a spell on the chain. |
| 24 | Tide Reading | Ritual | 1 water, 2 any |  | Draw 2 cards. |
| 25 | Frost Grip | Quick | 1 water |  | Exhaust a Bestia. |
| 65 | Tidewatch | Sigil | 1 water, 2 any |  | 1 water, 1 any, Exhaust: Draw a card. |
| 72 | Springkeeper | Bestia | 1 water, 1 any | 1 / 3 | 1 water, Exhaust: Exhaust a Bestia. |
| 108 | Minnow Swarm | Bestia | 1 water | 1 / 1 | Pack. |
| 109 | Mud Skipper | Bestia | 1 water | 1 / 1 | Stride (water). |
| 110 | Tide Crab | Bestia | 1 water, 1 any | 2 / 3 |  |
| 111 | Mist Sprite | Bestia | 1 water, 1 any | 1 / 1 | Flying. Veiled. |
| 112 | Pearl Diver | Bestia | 1 water, 1 any | 1 / 2 | Played: Foresee 2. |
| 113 | River Otter | Bestia | 1 water, 1 any | 2 / 2 | Ambush. |
| 114 | Reef Eel | Bestia | 1 water, 2 any | 3 / 2 | Stride (water). |
| 115 | Coral Sentinel | Bestia | 1 water, 2 any | 1 / 6 | Skyguard. Rooted. |
| 116 | Brine Serpent | Bestia | 1 water, 3 any | 4 / 4 | Stride (water). |
| 117 | Glacier Tortoise | Bestia | 1 water, 3 any | 2 / 7 |  |
| 118 | Fog Stalker | Bestia | 1 water, 2 any | 3 / 2 | Ambush. Veiled. |
| 119 | Kelp Lurker | Bestia | 1 water, 2 any | 2 / 4 | Immune to fire. |
| 120 | Drowned Sailor | Bestia | 1 water, 1 any | 2 / 1 | Died: The top 2 cards of the enemy deck go to the grave. |
| 121 | Archive Octopus | Bestia | 1 water, 3 any | 2 / 4 | Played: Draw a card. |
| 122 | Whirlpool Spirit | Bestia | 1 water, 2 any | 2 / 3 | Exhaust: The top 1 card of a master's deck go to the grave. |
| 123 | Tidecaller | Bestia | 1 water, 2 any | 1 / 3 | 1 any, Exhaust: Foresee 1. |
| 124 | Spring Nymph | Bestia | 1 water, 1 any | 1 / 2 | Exhaust: Add 1 water mana. |
| 125 | Thawing Giant | Bestia | 1 water, 2 any | 5 / 5 | Dawn: Pay 1 water, or: Bury this card. |
| 126 | Abyssal Kraken | Bestia | 2 water, 5 any | 7 / 8 | Daunting 2. |
| 127 | Storm Whale | Bestia | 2 water, 4 any | 6 / 7 |  |
| 128 | Mirror Carp | Bestia | 1 water, 2 any | 2 / 2 | Warded. Played: Exhaust an enemy Bestia. |
| 129 | Silt Elemental | Bestia | 1 water, 3 any | 3 / 5 | 1 water, 1 any: Regrow this card. |
| 130 | Counterwave | Quick | 1 water, 2 any |  | Dispel a spell on the chain. Draw a card. |
| 131 | Deep Insight | Ritual | X, 1 water |  | Draw X cards. |
| 132 | Omen of Tides | Ritual | 1 water |  | Foresee 3. |
| 133 | Ponder the Deep | Quick | 1 water, 1 any |  | Draw a card. Foresee 2. |
| 134 | Wearing Tide | Ritual | 1 water, 1 any |  | The top 4 cards of a master's deck go to the grave. |
| 135 | Undertow | Quick | 1 water, 1 any |  | Exhaust a Bestia. Draw a card. |
| 136 | Pulled Under | Ritual | 2 water, 2 any |  | Bury a Bestia. |
| 137 | Numbing Cold | Quick | 1 water |  | Give a Bestia -3/+0 this turn. |
| 138 | Rising Tide | Sigil | 1 water, 2 any |  | Your Bestias have Stride (water). |
| 139 | Mind Fog | Sigil | 1 water, 1 any |  | 1 any, Exhaust: The top 1 card of the enemy deck go to the grave. |
| 140 | Winter's Hold | Sigil | 2 water, 2 any |  | Enemy Bestias get -1/+0. Dawn: Pay 1 water, or: Bury this card. |
| 310 | Snowpup | Bestia | 1 water, 1 any | 2 / 2 | Skyguard. |
| 311 | Waddler | Bestia | 1 water, 2 any | 2 / 4 | Watchful. |
| 323 | Woolhorn Yak | Bestia | 1 water, 3 any | 3 / 5 | Pack. |
| 324 | Snowcap | Bestia | 1 water, 2 any | 2 / 4 | Skyguard. |
| 326 | Mudjaw | Bestia | 1 water, 3 any | 4 / 4 | Ambush. |
| 335 | Spoutle | Bestia | 1 water, 2 any | 1 / 4 | Played: 1 damage to any target. |
| 341 | Rimehulk Yeti | Bestia | 2 water, 3 any | 5 / 5 | Skyguard. |
| 342 | Geyser Drake | Bestia | 1 water, 3 any | 3 / 4 | Flying. |
| 343 | Merrow Raider | Bestia | 1 water, 2 any | 3 / 3 | Stride (water). |
| 345 | Kelpie | Bestia | 1 water, 3 any | 3 / 4 | Played: Exhaust an enemy Bestia. |
| 357 | Lakesong Undine | Bestia | 2 water, 3 any | 3 / 4 | 1 water, Exhaust: Dispel a spell on the chain. |
| 365 | Garm | Bestia | 2 water, 4 any | 6 / 5 | Pounce. Pack. |
| 366 | Rimetusk Ancient | Bestia | 2 water, 5 any | 7 / 7 | Overrun. |
| 373 | Giftbox Mimic | Bestia | 1 water, 1 any | 2 / 2 | Ambush. |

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
| 141 | Acorn Scout | Bestia | 1 earth | 1 / 2 |  |
| 142 | Thornling | Bestia | 1 earth | 1 / 1 | Venom. |
| 143 | Moss Toad | Bestia | 1 earth, 1 any | 1 / 3 | Exhaust: Add 1 earth mana. |
| 144 | Root Weaver | Bestia | 1 earth, 1 any | 2 / 2 | Skyguard. |
| 145 | Web Spinner | Bestia | 1 earth, 2 any | 1 / 4 | Skyguard. Venom. |
| 146 | Bramble Boar | Bestia | 1 earth, 2 any | 3 / 3 | Overrun. |
| 147 | Timber Wolf | Bestia | 1 earth, 1 any | 2 / 2 | Pack. |
| 148 | Alpha Wolf | Bestia | 1 earth, 3 any | 4 / 4 | Pack. |
| 149 | Stonehide Rhino | Bestia | 1 earth, 3 any | 4 / 4 | Overrun. |
| 150 | Elder Treant | Bestia | 1 earth, 4 any | 4 / 7 | Skyguard. |
| 151 | Grove Troll | Bestia | 1 earth, 2 any | 3 / 2 | 1 earth: Regrow this card. |
| 152 | Cave Bear | Bestia | 1 earth, 3 any | 5 / 4 |  |
| 153 | Burrowing Mole | Bestia | 1 earth, 1 any | 2 / 1 | Stride (earth). |
| 154 | Canopy Prowler | Bestia | 1 earth, 2 any | 3 / 2 | Ambush. |
| 155 | Ironbark Guardian | Bestia | 1 earth, 2 any | 1 / 6 | Rooted. |
| 156 | Lichen Elk | Bestia | 1 earth, 2 any | 2 / 3 | Warded. |
| 157 | Seedbearer | Bestia | 1 earth, 1 any | 1 / 2 | Died: Draw a card. |
| 158 | Quake Mammoth | Bestia | 2 earth, 4 any | 7 / 6 | Overrun. |
| 159 | World Serpent | Bestia | 2 earth, 6 any | 8 / 9 | Daunting 2. |
| 160 | Sporeback | Bestia | 1 earth, 3 any | 3 / 4 | Died: Gain 3 health. |
| 161 | Hungering Hydra | Bestia | 1 earth, 2 any | 4 / 5 | Overrun. Dawn: Pay 1 earth, or: 2 damage to you. |
| 162 | Granite Golem | Bestia | 1 earth, 4 any | 3 / 6 | Unbreakable. |
| 163 | Herd Leader | Bestia | 1 earth, 3 any | 3 / 3 | Played: Give a Bestia of yours +2/+2 this turn. |
| 164 | Sapling Shepherd | Bestia | 1 earth, 1 any | 1 / 3 | 1 earth, Exhaust: Give a Bestia +1/+1 this turn. |
| 165 | Second Skin | Quick | 1 earth |  | Regrow a Bestia. |
| 166 | Overgrowth Surge | Quick | 1 earth, 1 any |  | Give a Bestia +4/+4 this turn. |
| 167 | Wild Harvest | Ritual | 1 earth, 1 any |  | Add 3 earth mana. |
| 168 | Avalanche | Ritual | X, 1 earth, 1 any |  | X damage to an enemy Bestia. |
| 169 | Snare Roots | Quick | 1 earth |  | Exhaust an enemy Bestia. |
| 170 | Mauling | Ritual | 1 earth, 2 any |  | 4 damage to an enemy Bestia. |
| 171 | Thick Hides | Sigil | 2 earth, 2 any |  | Your Bestias get +1/+1. |
| 172 | Tangled Canopy | Sigil | 1 earth, 1 any |  | Your Bestias have Skyguard. |
| 173 | Pack Instinct | Sigil | 1 earth, 1 any |  | Your Bestias have Pack. |
| 174 | Fertile Soil | Sigil | 1 earth, 1 any |  | Exhaust: Add 1 earth mana. |
| 308 | Leafcrawler | Bestia | 1 earth | 1 / 1 | Played: Exhaust an enemy Bestia. |
| 317 | Bristlehog | Bestia | 1 earth, 1 any | 2 / 3 |  |
| 321 | Honeymaw | Bestia | 1 earth, 3 any | 4 / 4 | Eager. |
| 322 | Crag Ram | Bestia | 1 earth, 2 any | 3 / 3 | Stride (earth). |
| 329 | Dune Scarab | Bestia | 1 earth, 1 any | 1 / 1 | Died: Draw a card. |
| 334 | Boulderkin | Bestia | 2 earth, 3 any | 4 / 6 | Daunting 2. |
| 336 | Snapvine | Bestia | 1 earth, 1 any | 3 / 3 | Rooted. |
| 339 | Weeping Willow | Bestia | 1 earth, 3 any | 4 / 6 | Rooted. |
| 340 | Needlewalker | Bestia | 1 earth, 2 any | 1 / 4 | Skyguard. Played: Gain 2 health. |
| 349 | Dune Devourer | Bestia | 2 earth, 3 any | 5 / 5 | Ambush. |
| 356 | Orc Overlord | Bestia | 2 earth, 3 any | 4 / 4 | Pack. Played: Give a Bestia of yours +2/+2 this turn. |
| 360 | Ancient Rootfather | Bestia | 3 earth, 4 any | 6 / 8 | Rooted. Played: Gain 3 health. |
| 379 | Sand Spiderling | Bestia | 1 earth, 1 any | 2 / 2 | Ambush. |
| 381 | Biteleaf | Bestia | 1 earth | 2 / 2 | Rooted. |

### Fire

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 1 | Ember Vent | Wellspring |  |  | Exhaust: 1 fire mana. |
| 7 | Cinderpup | Bestia | 1 fire | 1 / 1 | Eager. |
| 8 | Sulphur Imp | Bestia | 1 fire | 1 / 1 | Played: 1 damage to any target. |
| 9 | Salamander | Bestia | 1 fire, 1 any | 2 / 1 | Pounce. |
| 10 | Flamestripe | Bestia | 1 fire, 2 any | 3 / 2 | Eager. |
| 11 | Magmaslug | Bestia | 1 fire, 2 any | 2 / 4 | Died: 2 damage to the enemy master. |
| 12 | Ember Phoenix | Bestia | 2 fire, 3 any | 4 / 3 | Flying. Eager. |
| 13 | Magma Titan | Bestia | 2 fire, 4 any | 6 / 6 | Overrun. |
| 14 | Cinder Bolt | Quick | 1 fire |  | 2 damage to any target. |
| 15 | Eruption | Ritual | 1 fire, 2 any |  | 5 damage to any target. |
| 67 | Kindled Fury | Sigil | 1 fire, 1 any |  | Your Bestias have Eager. |
| 71 | Emberspitter | Bestia | 1 fire, 1 any | 1 / 2 | Exhaust: 1 damage to any target. |
| 74 | Ashling | Bestia | 1 fire | 2 / 1 |  |
| 75 | Coalback Beetle | Bestia | 1 fire, 1 any | 2 / 3 |  |
| 76 | Blaze Hound | Bestia | 1 fire, 1 any | 3 / 1 | Eager. |
| 77 | Lava Hopper | Bestia | 1 fire, 1 any | 2 / 2 | Stride (earth). |
| 78 | Scorch Lizard | Bestia | 1 fire, 2 any | 3 / 3 | Immune to fire. |
| 79 | Emberwing Bat | Bestia | 1 fire, 2 any | 2 / 2 | Flying. Eager. |
| 80 | Furnace Golem | Bestia | 1 fire, 3 any | 4 / 5 |  |
| 81 | Kiln Guardian | Bestia | 1 fire, 1 any | 1 / 5 | Rooted. |
| 82 | Flarecat | Bestia | 1 fire, 2 any | 3 / 2 | Pounce. Ambush. |
| 83 | Pyre Jackal | Bestia | 1 fire, 1 any | 2 / 1 | Pack. |
| 84 | Cinder Wolf | Bestia | 1 fire, 2 any | 3 / 2 | Eager. Pack. |
| 85 | Slag Brute | Bestia | 1 fire, 3 any | 5 / 3 | Daunting 2. |
| 86 | Molten Ram | Bestia | 1 fire, 3 any | 4 / 3 | Overrun. Eager. |
| 87 | Smoke Djinn | Bestia | 1 fire, 3 any | 3 / 3 | Flying. Veiled. |
| 88 | Volcano Drake | Bestia | 2 fire, 3 any | 5 / 4 | Flying. |
| 89 | Inferno Wurm | Bestia | 2 fire, 5 any | 8 / 6 | Overrun. |
| 90 | Wildfire Spirit | Bestia | 1 fire, 2 any | 5 / 2 | Eager. Dawn: Pay 1 fire, or: 2 damage to you. |
| 91 | Bonfire Dancer | Bestia | 1 fire, 1 any | 1 / 2 | 1 fire: Give this card +1/+0 this turn. |
| 92 | Powder Imp | Bestia | 1 fire | 1 / 1 | Sacrifice: 2 damage to any target. |
| 93 | Fuse Beetle | Bestia | 1 fire, 1 any | 2 / 1 | Died: 2 damage to the enemy master. |
| 94 | Flamecaller | Bestia | 1 fire, 2 any | 2 / 2 | Played: 2 damage to any target. |
| 95 | Hearth Sprite | Bestia | 1 fire, 1 any | 1 / 2 | Exhaust: Add 1 fire mana. |
| 96 | Phoenix Chick | Bestia | 1 fire, 1 any | 1 / 1 | Flying. 1 fire: Regrow this card. |
| 97 | Obsidian Colossus | Bestia | 2 fire, 4 any | 5 / 6 | Unbreakable. |
| 98 | Stray Spark | Quick | 1 fire |  | 1 damage to any target. Draw a card. |
| 99 | Flame Lash | Quick | 1 fire, 1 any |  | 3 damage to any target. |
| 100 | Rain of Cinders | Ritual | X, 1 fire |  | X damage to any target. |
| 101 | Meteor Shower | Ritual | 2 fire, 3 any |  | 4 damage to an enemy Bestia. 4 damage to the enemy master. |
| 102 | Battle Fury | Quick | 1 fire |  | Give a Bestia +3/+0 this turn. |
| 103 | Melt Down | Ritual | 1 fire, 2 any |  | Destroy a Relic or Sigil. 2 damage to the enemy master. |
| 104 | Stoke | Ritual | 1 fire |  | Add 3 fire mana. |
| 105 | Searing Brand | Ritual | 1 fire, 2 any |  | 4 damage to a Bestia. 1 damage to you. |
| 106 | Stampede Fire | Sigil | 1 fire, 2 any |  | Your Bestias have Overrun. |
| 107 | Burning Ground | Sigil | 2 fire, 1 any |  | 1 fire, Exhaust: 1 damage to the enemy master. Dawn: Pay 1 any, or: Bury this card. |
| 309 | Pecklet | Bestia | 1 fire | 1 / 1 | Skyguard. |
| 333 | Basker | Bestia | 1 fire, 1 any | 2 / 2 | 1 fire: Give this card +1/+0 this turn. |
| 354 | Golden Scarab | Bestia | 2 fire, 2 any | 3 / 4 | Veiled. Died: Draw 2 cards. |
| 359 | Ninefold Vixen | Bestia | 2 fire, 3 any | 3 / 3 | Eager. Played: 3 damage to any target. |
| 370 | Ember Sovereign | Bestia | 3 fire, 4 any | 7 / 6 | Immune to fire. Died: 3 damage to the enemy master. |
| 372 | Grinlantern | Bestia | 1 fire, 1 any | 1 / 2 | Died: 2 damage to the enemy master. |

### Wind

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 4 | Gale Ridge | Wellspring |  |  | Exhaust: 1 wind mana. |
| 35 | Buzzlet | Bestia | 1 wind | 1 / 1 | Flying. |
| 36 | Scythid | Bestia | 1 wind, 1 any | 2 / 1 | Pounce. |
| 37 | Glimmerwing | Bestia | 1 wind, 1 any | 1 / 2 | Flying. |
| 38 | Hookbeak | Bestia | 1 wind, 2 any | 2 / 2 | Flying. |
| 39 | Harpy | Bestia | 1 wind, 2 any | 2 / 1 | Flying. Pounce. |
| 40 | Storm Heron | Bestia | 1 wind, 3 any | 3 / 3 | Flying. Watchful. |
| 41 | Stormcaller Roc | Bestia | 2 wind, 4 any | 5 / 5 | Flying. |
| 42 | Sudden Gust | Quick | 1 wind |  | Exhaust a Bestia. |
| 43 | Tailwind | Quick | 1 wind |  | Give a Bestia +2/+0 this turn. Draw a card. |
| 68 | High Winds | Sigil | 2 wind, 2 any |  | Your Bestias have Flying. |
| 175 | Dust Mote | Bestia | 1 wind | 1 / 1 | Ambush. |
| 176 | Kite Lizard | Bestia | 1 wind, 1 any | 2 / 1 | Flying. |
| 177 | Sparrow Flock | Bestia | 1 wind, 1 any | 1 / 2 | Flying. Pack. |
| 178 | Cliff Goat | Bestia | 1 wind, 1 any | 2 / 3 |  |
| 179 | Gale Fox | Bestia | 1 wind, 1 any | 2 / 2 | Eager. |
| 180 | Cloud Ray | Bestia | 1 wind, 3 any | 3 / 4 | Flying. |
| 181 | Zephyr Hawk | Bestia | 1 wind, 2 any | 3 / 1 | Flying. Pounce. |
| 182 | Thunder Ram | Bestia | 1 wind, 2 any | 3 / 3 | Pounce. |
| 183 | Sky Whale | Bestia | 2 wind, 4 any | 5 / 7 | Flying. |
| 184 | Tempest Dragon | Bestia | 2 wind, 5 any | 7 / 6 | Flying. Overrun. |
| 185 | Wind Dancer | Bestia | 1 wind, 2 any | 2 / 2 | Flying. Veiled. |
| 186 | Squall Owl | Bestia | 1 wind, 2 any | 2 / 2 | Flying. Ambush. |
| 187 | Echo Bat | Bestia | 1 wind, 1 any | 1 / 1 | Flying. Played: Foresee 1. |
| 188 | Weather Seer | Bestia | 1 wind, 1 any | 1 / 2 | Exhaust: Foresee 1. |
| 189 | Stormcrow | Bestia | 1 wind, 2 any | 2 / 1 | Flying. Died: Draw a card. |
| 190 | Spark Mantis | Bestia | 1 wind, 2 any | 2 / 3 | Pounce. Ambush. |
| 191 | Peak Griffin | Bestia | 1 wind, 3 any | 4 / 3 | Flying. Watchful. |
| 192 | Nimbus Guardian | Bestia | 1 wind, 2 any | 1 / 5 | Flying. Rooted. |
| 193 | Windrider Nomad | Bestia | 1 wind, 2 any | 2 / 3 | Skyguard. Watchful. |
| 194 | Jetstream Swift | Bestia | 1 wind, 2 any | 3 / 1 | Flying. Eager. |
| 195 | Dune Runner | Bestia | 1 wind, 1 any | 2 / 1 | Stride (wind). |
| 196 | Hurricane Elemental | Bestia | 1 wind, 3 any | 5 / 5 | Flying. Dawn: Pay 1 wind, or: Bury this card. |
| 197 | Aether Moth | Bestia | 1 wind, 1 any | 0 / 2 | Flying. Exhaust: Add 1 wind mana. |
| 198 | Thunderbird | Bestia | 2 wind, 3 any | 5 / 4 | Flying. Eager. |
| 199 | Mistral Stag | Bestia | 1 wind, 3 any | 4 / 4 | Warded. |
| 200 | Sandstorm Djinn | Bestia | 1 wind, 4 any | 4 / 5 | Flying. Immune to earth. |
| 201 | Thunderclap | Quick | 1 wind, 1 any |  | 2 damage to any target. Foresee 1. |
| 202 | Scattering Gale | Ritual | X, 1 wind |  | The top X cards of a master's deck go to the grave. |
| 203 | Read the Winds | Ritual | 1 wind |  | Foresee 4. |
| 204 | Whirlwind | Ritual | 1 wind, 2 any |  | Destroy a Relic or Sigil. Draw a card. |
| 205 | Swept Away | Quick | 1 wind, 2 any |  | Dispel a spell on the chain. |
| 206 | Storm Front | Ritual | 1 wind, 3 any |  | 2 damage to the enemy master. Draw 2 cards. |
| 207 | Cyclone | Ritual | 2 wind, 2 any |  | Banish a Bestia. |
| 208 | Eye of the Storm | Sigil | 1 wind, 2 any |  | Your Bestias have Warded. |
| 209 | Sky Lanterns | Sigil | 1 wind, 1 any |  | 1 any, Exhaust: Foresee 2. |
| 338 | Stormstrider | Bestia | 1 wind, 3 any | 4 / 3 | Pounce. Eager. |
| 346 | Stormback Ape | Bestia | 1 wind, 3 any | 4 / 4 | Pack. |
| 350 | Canyon Wyvern | Bestia | 2 wind, 3 any | 4 / 4 | Flying. Skyguard. |
| 355 | Hive Queen | Bestia | 2 wind, 3 any | 2 / 5 | Flying. 1 wind, Exhaust: 1 damage to any target. |
| 367 | Jade Sky Serpent | Bestia | 3 wind, 4 any | 6 / 6 | Flying. Played: Foresee 3. |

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
| 210 | Candle Mouse | Bestia | 1 holy | 1 / 1 | Warded. |
| 211 | Dawn Lark | Bestia | 1 holy, 1 any | 1 / 1 | Flying. Leech. |
| 212 | Chapel Hound | Bestia | 1 holy, 1 any | 2 / 2 | Pack. |
| 213 | Lantern Bearer | Bestia | 1 holy, 1 any | 1 / 3 | Immune to shadow. |
| 214 | Oathbound Squire | Bestia | 1 holy, 1 any | 2 / 2 | Pounce. |
| 215 | White Stag | Bestia | 1 holy, 2 any | 3 / 3 | Warded. |
| 216 | Temple Lion | Bestia | 1 holy, 2 any | 3 / 3 | Watchful. |
| 217 | Radiant Pegasus | Bestia | 1 holy, 2 any | 2 / 3 | Flying. Watchful. |
| 218 | Shield Maiden | Bestia | 1 holy, 2 any | 2 / 4 | Watchful. |
| 219 | Sun Priest | Bestia | 1 holy, 2 any | 1 / 3 | Exhaust: Gain 2 health. |
| 220 | Mercy Angel | Bestia | 1 holy, 3 any | 3 / 4 | Flying. Leech. |
| 221 | Stone Saint | Bestia | 1 holy, 2 any | 0 / 6 | Rooted. Unbreakable. |
| 222 | Blessed Unicorn | Bestia | 1 holy, 3 any | 3 / 4 | Immune to shadow. Played: Gain 3 health. |
| 223 | Dawnblade Knight | Bestia | 1 holy, 3 any | 4 / 3 | Pounce. Watchful. |
| 224 | Reliquary Guard | Bestia | 1 holy, 1 any | 1 / 4 | Rooted. |
| 225 | Pilgrim | Bestia | 1 holy | 1 / 1 | Played: Gain 2 health. |
| 226 | Halo Wisp | Bestia | 1 holy, 1 any | 1 / 1 | Exhaust: Add 1 holy mana. |
| 227 | Archon of Dawn | Bestia | 2 holy, 4 any | 5 / 5 | Flying. Watchful. |
| 228 | Seraph of Judgment | Bestia | 2 holy, 6 any | 4 / 5 | Flying. Played: Banish an enemy Bestia. |
| 229 | Eternal Sentinel | Bestia | 1 holy, 4 any | 4 / 5 | Unbreakable. |
| 230 | Martyr | Bestia | 1 holy, 1 any | 2 / 1 | Sacrifice: Gain 4 health. |
| 231 | Guardian Spirit | Bestia | 1 holy, 2 any | 2 / 2 | Ambush. Played: Regrow a Bestia of yours. |
| 232 | Sunscale Wyrm | Bestia | 2 holy, 3 any | 5 / 5 | Leech. |
| 233 | Choir of Three | Bestia | 1 holy, 3 any | 3 / 3 | Watchful. Pack. |
| 234 | Final Rest | Ritual | 2 holy, 2 any |  | Banish a Bestia. |
| 235 | Guardian's Vow | Quick | 1 holy, 1 any |  | Give a Bestia +1/+3 this turn. Gain 2 health. |
| 236 | Rite of Renewal | Ritual | X, 1 holy |  | Gain X health. Draw a card. |
| 237 | Cleansing Light | Ritual | 1 holy, 1 any |  | Destroy a Relic or Sigil. Gain 3 health. |
| 238 | Judgment Ray | Ritual | 1 holy, 2 any |  | 5 damage to a Bestia. |
| 239 | Stand Firm | Quick | 1 holy |  | Give a Bestia of yours +0/+2 this turn. Draw a card. |
| 240 | Dawn Chorus | Ritual | 1 holy, 2 any |  | Gain 3 health. Draw 2 cards. |
| 241 | Blinding Light | Quick | 1 holy |  | Exhaust an enemy Bestia. |
| 242 | Aura of Mercy | Sigil | 1 holy, 1 any |  | Your Bestias have Leech. |
| 243 | Light Eternal | Sigil | 2 holy, 2 any |  | Your Bestias have Immune to shadow. |
| 244 | Tithe | Sigil | 1 holy, 1 any |  | 1 holy, 1 any, Exhaust: Draw a card. Dawn: Pay 1 any, or: Bury this card. |

### Shadow

| Id | Card | Kind | Cost | Attack / Health | Text |
|---|---|---|---|---|---|
| 6 | Dusk Hollow | Wellspring |  |  | Exhaust: 1 shadow mana. |
| 52 | Duskstalker | Bestia | 1 shadow | 2 / 1 |  |
| 53 | Baphor | Bestia | 1 shadow, 2 any | 4 / 3 | Played: 2 damage to you. |
| 54 | Fallen Seraph | Bestia | 2 shadow, 3 any | 4 / 4 | Flying. |
| 55 | Deathbringer of Doom | Bestia | 2 shadow, 5 any | 7 / 6 | Played: Destroy an enemy Bestia. |
| 56 | Snuff Out | Quick | 2 shadow, 1 any |  | Destroy a Bestia. |
| 57 | Blood Tithe | Ritual | 1 shadow, 1 any |  | 2 damage to the enemy master. Gain 2 health. |
| 58 | Wither | Quick | 1 shadow |  | Give a Bestia -2/-2 this turn. |
| 59 | Dark Bargain | Ritual | 1 shadow |  | Draw 2 cards. 2 damage to you. |
| 70 | Creeping Dread | Sigil | 2 shadow, 2 any |  | Enemy Bestias get -1/-1. |
| 245 | Grave Rat | Bestia | 1 shadow | 1 / 1 | Died: The top 1 card of the enemy deck go to the grave. |
| 246 | Bog Viper | Bestia | 1 shadow | 1 / 1 | Venom. |
| 247 | Bloodfly | Bestia | 1 shadow | 1 / 1 | Leech. |
| 248 | Crypt Spider | Bestia | 1 shadow, 1 any | 1 / 3 | Skyguard. Venom. |
| 249 | Ghoul | Bestia | 1 shadow, 1 any | 2 / 2 | 1 shadow: Regrow this card. |
| 250 | Night Bat | Bestia | 1 shadow, 1 any | 2 / 1 | Flying. |
| 251 | Vampire Thrall | Bestia | 1 shadow, 2 any | 3 / 2 | Leech. |
| 252 | Shade | Bestia | 1 shadow, 2 any | 2 / 2 | Veiled. Daunting 2. |
| 253 | Marsh Lurker | Bestia | 1 shadow, 2 any | 3 / 2 | Stride (shadow). |
| 254 | Bone Hound | Bestia | 1 shadow, 1 any | 2 / 2 | Pack. |
| 255 | Plague Bearer | Bestia | 1 shadow, 2 any | 2 / 3 | Venom. |
| 256 | Carrion Crow | Bestia | 1 shadow, 2 any | 2 / 2 | Flying. Died: 1 damage to the enemy master. |
| 257 | Cultist | Bestia | 1 shadow | 1 / 1 | 1 shadow, Sacrifice: Draw a card. |
| 258 | Soul Collector | Bestia | 1 shadow, 4 any | 3 / 4 | Played: Bury an enemy Bestia. |
| 259 | Pit Demon | Bestia | 2 shadow, 3 any | 6 / 6 | Flying. Dawn: Pay 1 shadow, or: 3 damage to you. |
| 260 | Lord of Dusk | Bestia | 2 shadow, 4 any | 5 / 5 | Flying. Leech. |
| 261 | Nightmare | Bestia | 1 shadow, 3 any | 4 / 3 | Eager. Daunting 2. |
| 262 | Wight | Bestia | 1 shadow, 3 any | 4 / 4 | Immune to holy. |
| 263 | Abyss Horror | Bestia | 2 shadow, 5 any | 8 / 7 | Daunting 3. |
| 264 | Skeleton Guard | Bestia | 1 shadow, 1 any | 1 / 2 | 1 any: Regrow this card. |
| 265 | Mind Leech | Bestia | 1 shadow, 2 any | 2 / 2 | Played: The top 3 cards of the enemy deck go to the grave. |
| 266 | Assassin Moth | Bestia | 1 shadow, 2 any | 1 / 1 | Flying. Ambush. Venom. |
| 267 | Tomb Sentinel | Bestia | 1 shadow, 2 any | 2 / 5 | Rooted. |
| 268 | Bloodbound Brute | Bestia | 1 shadow, 1 any | 4 / 3 | Dawn: Pay 1 shadow, or: 1 damage to you. |
| 269 | Dark Acolyte | Bestia | 1 shadow, 1 any | 1 / 2 | Exhaust: Add 1 shadow mana. |
| 270 | Deathless Knight | Bestia | 2 shadow, 2 any | 4 / 3 | Unbreakable. |
| 271 | Whisper Wraith | Bestia | 1 shadow, 3 any | 3 / 4 | Leech. Veiled. |
| 272 | Siphon | Ritual | X, 1 shadow |  | X damage to the enemy master. Gain X health. |
| 273 | Unmake | Ritual | 1 shadow, 2 any |  | Bury a Bestia. |
| 274 | Mind Rot | Ritual | 1 shadow, 2 any |  | The top 3 cards of the enemy deck go to the grave. 2 damage to the enemy master. |
| 275 | Sapping Curse | Quick | 1 shadow, 1 any |  | Give a Bestia -4/+0 this turn. Draw a card. |
| 276 | Play Dead | Quick | 1 shadow |  | Regrow a Bestia of yours. |
| 277 | Dark Offering | Ritual | 1 shadow |  | Add 3 shadow mana. |
| 278 | Tainted Fangs | Sigil | 2 shadow, 2 any |  | Your Bestias have Venom. |
| 279 | Fearful Night | Sigil | 1 shadow, 2 any |  | Your Bestias have Daunting 2. |
| 280 | Open Graves | Sigil | 1 shadow, 1 any |  | 1 shadow, Exhaust: Regrow a Bestia of yours. |
| 312 | Stingtail | Bestia | 1 shadow, 1 any | 1 / 1 | Skyguard. Venom. |
| 314 | Bogsnail | Bestia | 1 shadow, 1 any | 1 / 2 | Venom. |
| 315 | Puffcap | Bestia | 1 shadow | 1 / 2 | Died: 1 damage to the enemy master. |
| 316 | Lanternwisp | Bestia | 1 shadow, 1 any | 1 / 2 | Flying. |
| 325 | War Wraith | Bestia | 2 shadow, 3 any | 4 / 4 | Leech. Daunting 2. |
| 327 | Bloatfrog | Bestia | 1 shadow, 2 any | 2 / 3 | Venom. |
| 328 | Drowned One | Bestia | 1 shadow, 2 any | 3 / 3 | Ambush. |
| 330 | Mummy | Bestia | 1 shadow, 3 any | 3 / 5 | Watchful. |
| 331 | Sidewinder | Bestia | 1 shadow, 2 any | 2 / 2 | Skyguard. Venom. |
| 344 | Dustwraith | Bestia | 1 shadow, 3 any | 3 / 4 | Veiled. Daunting 2. |
| 347 | Banshee | Bestia | 1 shadow, 3 any | 2 / 2 | Flying. Played: 2 damage to any target. |
| 348 | Hydra | Bestia | 2 shadow, 3 any | 5 / 5 | 1 shadow: Regrow this card. |
| 351 | Rift Crawler | Bestia | 2 shadow, 3 any | 5 / 5 | Veiled. |
| 352 | Fallen Knight | Bestia | 2 shadow, 3 any | 3 / 4 | Watchful. Unbreakable. |
| 358 | Drowned Captain | Bestia | 2 shadow, 3 any | 4 / 4 | Pack. Played: The top 3 cards of the enemy deck go to the grave. |
| 361 | Lantern Mother | Bestia | 2 shadow, 2 any | 2 / 4 | Flying. 1 shadow, Exhaust: 1 damage to any target. |
| 362 | Sand Pharaoh | Bestia | 2 shadow, 4 any | 5 / 6 | Died: 4 damage to the enemy master. |
| 363 | Rafflesia Queen | Bestia | 2 shadow, 3 any | 2 / 6 | Skyguard. Rooted. Venom. 1 shadow, Exhaust: 1 damage to any target. |
| 364 | Fumarole Dragon | Bestia | 2 shadow, 4 any | 4 / 5 | Flying. Venom. |
| 368 | The Hollow King | Bestia | 3 shadow, 4 any | 6 / 6 | Leech. Daunting 2. |
| 369 | Ossuary Wyrm | Bestia | 2 shadow, 5 any | 6 / 6 | Flying. Immune to shadow. |
| 371 | Mire Mother | Bestia | 2 shadow, 5 any | 6 / 8 | Venom. Dawn: Pay 1 shadow, or: 2 damage to you. |
| 374 | Not-a-Blob | Bestia | 1 shadow, 1 any | 2 / 2 | Veiled. |
| 375 | Restless Levy | Bestia | 1 shadow, 1 any | 2 / 2 | 1 shadow: Regrow this card. |
| 376 | Grave Wisp | Bestia | 1 shadow, 1 any | 1 / 1 | Flying. Leech. |
| 377 | Oathbound Revenant | Bestia | 1 shadow, 3 any | 3 / 4 | Skyguard. Watchful. |
| 378 | Lurelight | Bestia | 1 shadow, 1 any | 1 / 3 | Played: Exhaust an enemy Bestia. |
| 380 | Bog Cobra | Bestia | 1 shadow, 2 any | 2 / 3 | Venom. |

<!-- cards:end -->

## The card format

A card is data. The effects come from a fixed list: `damage`, `gain_health`, `draw`, `pump`,
`destroy`, `bury`, `banish`, `regrow`, `exhaust`, `dispel`, `mana`, `mill`, `foresee`,
`reshuffle_grave`. The lasting effects of a Relic or Sigil are `boost` and `grant`. An ability
has a `cost`, an `exhaust` flag, a `sacrifice` flag and `effects`. A card with `"x": true` may
use `"x"` as an amount. An `upkeep` has a `cost` and the effects of `or`.

```json
{"id": 8, "name": "Sulphur Imp", "kind": "bestia", "cost": {"fire": 1}, "attack": 1, "health": 1,
 "played": [{"damage": {"amount": 1, "to": "any"}}]}
```

A new card takes the next id at the end of the file. The SHA-256 of the file is the rules hash, so
any change gives a new rules version. After a change, record the match again:

```bash
BLESS=1 cargo test --test first_hunt --test transcript --test readme
```

### Balance

The set follows one rule of thumb. A Bestia has about two points per mana of its cost, plus one.
A point is one attack or one health. A keyword costs points: Flying and Venom 2, Unbreakable 3,
Leech 1.5, most others 1. Rooted and an upkeep give points back. A `Played` effect costs what a
spell with that effect would cost. So two cards of the same cost are close in strength, and a
strong keyword sits on a small body.

Each element has 46 to 74 cards and its own themes. Shadow is the largest because the poison,
ghost and undead species of the world all play as Shadow:

| Element | Themes |
|---|---|
| Fire | Damage, Eager, X damage, Bestias that burn out |
| Water | Draw, Foresee, Mill, Dispel, Stride |
| Earth | Large Bestias, Overrun, Regrow, mana, Packs |
| Wind | Flying, Ambush, Foresee |
| Holy | Health, Watchful, Leech, Unbreakable, Banish |
| Shadow | Venom, Leech, Bury, Daunting, Sacrifice, strong Bestias with an upkeep |

The numbers are a first draft. Nobody has played the set between people yet.

## Kept simple on purpose

- The simple opponent of the demo and the tests never forms a pack and keeps a foreseen deck top
  as it is.
- No effect makes the other master choose, for example which Bestia to sacrifice. An upkeep is
  the same each turn and does not grow.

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
