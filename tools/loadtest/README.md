# loadtest

Headless game clients that ramp up against a running zone and report what each player count costs: tick time,
dropped steps, CPU, heap and resident memory per player, and bytes sent per player.

The bots log in with tokens they sign themselves, so only the zone has to run (with its database and Valkey).
No login-server and no game client are needed. Each bot makes one master on its first run and reuses it later.

## Run

Start the zone, then:

```bash
./gradlew :loadtest:run --args="--steps=0,50,100,200,400 --zone-pid=$(pgrep -f ZoneServerApplication)"
```

Keep the machine quiet during a run: a second build or test run changes the numbers.

| Option | Default | Meaning |
|---|---|---|
| `--steps` | `0,50,100,200,400` | Player counts to hold, in order. Start with 0 for the baseline. |
| `--settle-seconds` | 30 | Wait after a step is connected, before measuring. |
| `--hold-seconds` | 60 | Measured time per step. |
| `--behaviour` | `walk` | What the bots do, see below. |
| `--spawn` | `spread` | `spread` uses every start town in turn; `crowd` puts all players into one. |
| `--zone-pid` | none | Zone JVM on this machine: forces a GC before each heap read and reads the resident set. |
| `--host`, `--port` | `127.0.0.1`, `8090` | The game socket. |
| `--metrics-url` | `http://127.0.0.1:8092/metrics` | The zone's Prometheus endpoint. |
| `--jwt-secret` | dev secret | Or the `LOADTEST_JWT_SECRET` environment variable. |
| `--first-account` | 900000 | Bot `n` plays account `first-account + n`. |
| `--csv` | none | Also write the table to this file. |
| `--metrics-dump` | none | Directory for the zone's raw metrics at the start and end of each step. |

Further options: `--connects-per-second`, `--walk-radius`, `--move-interval-seconds`.

## Behaviours

| Value | What a bot does |
|---|---|
| `idle` | Stays connected. |
| `walk` | Clicks a random place nearby every few seconds, once the last walk ended. |
| `prepare` | Equips its master once with GM commands: level, sword, potions, coins, Basic Skill. Needs the dev secret. |
| `play` | Plays. Of ten bots, five hunt and loot, two shop, two talk to townsfolk, one strolls and chats. |

`play` needs prepared masters, and the masters have to exist before `prepare`: a master created by a GM account also
gets the GM bestia. So on a fresh database run `idle`, then `prepare`, then `play`, with 20 seconds in between for the
logout protection to end. Shops only open by day. Start the zone with `WORLDTIME_WORLDEPOCH` set to about three hours
ago (UTC), then it is morning in the game.

After the table, `play` prints what the players did in the measured time. Check it before you trust the numbers: a
run with few kills or trades did not test fights or shops.

## Reading the result

- Without `--zone-pid` the heap column includes garbage and is only an upper bound.
- `heap kB/player` and `rss kB/player` are the difference to the first step, divided by the players added.
- Run once with `--behaviour=idle` and once with `walk`. The idle run is the cost of a connection and its
  stream; the difference is the cost of simulation.
- The table says how much a step costs, not where the time goes. For that, pass `--metrics-dump` and compare
  `zone_system_duration_seconds_sum` per system between the two files of a step.
- On loopback the bots connect from many `127.x.y.z` addresses, so `socket.max-connections-per-address` can stay
  as it is. Against another host raise that setting for the test.
