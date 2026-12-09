# Bestiarium engine

Rules engine of the Bestiarium card game, a spike. The design is in the docs:
[Bestiarium](https://docs.bestia-game.net/docs/mechanics/ideas/bestiarium/).

The crate is pure logic without I/O. It is not part of the Gradle build.

```bash
cargo test
```

```bash
cargo clippy --all-targets
```

```bash
cargo build --target wasm32-unknown-unknown
```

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
