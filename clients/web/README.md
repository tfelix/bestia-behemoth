# Bestia Web Client

The web client: an installable PWA for looking in on your Masters and Bestia while you are away from the
game. It talks JSON to `api-server` (`/v1/web-client/...`) and signs in through `login-server`
(`/api/v1/auth/web-client/...`). Design: bestia-docs `mechanics/web-client.md` and `server/api-server.md`.

## Running it

Start the servers first, zone before api-server (the zone's compose file brings up Valkey):

```
./gradlew :zone-server:bootRun
./gradlew :login-server:bootRun
./gradlew :api-server:bootRun
```

The game client needs the api-server as well: its map comes from there, not from the zone.

Then the app on http://localhost:5173, whose dev server proxies `/api/v1/auth` and `/v1/web-client` to the servers:

```
npm install
npm run dev
```

Signing in uses a passkey on the login server's page, as in the game. Notifications need a real browser that
allows them; on iPhone and iPad only once the app is on the Home Screen.

## Checks

`npm run check` (svelte-check) and `npm test` (vitest), or `./gradlew webClientCheck` from the repository root.

`src/lib/api/schema.d.ts` is generated from the api-server's OpenAPI document. After changing a REST DTO:

```
./gradlew :api-server:test --tests net.bestia.api.OpenApiDocumentTest
npm run gen:api
```

## Names and pictures

Item and bestia names come from the game client's own tables (`clients/godot/src/Localization/items.csv` and
`bestias.csv`), read at build time by the `bestia-names` plugin in `vite.config.ts`. The server only sends
identifiers.

Item icons, bestia portraits and skill icons come from the game client too. The plugin in `gameArt.ts` reads its
resources (`Game/Item`, `Game/Bestia/DB`, `Game/Attack/DB`) and finds each picture by the identifier the server uses,
so a new item needs nothing here. Use `ItemIcon.svelte`, `Portrait.svelte` or `lib/art.ts`. `npm test` fails when a
server item has no icon or a picture is too large for a phone.

There are over a thousand pictures, so they are files of their own rather than part of the script, and the service
worker keeps each one once it has been shown instead of loading all of them at install.

## Layout

Every page is laid out for a phone first, and wider screens only add to it:

| Width | Navigation | Pages |
|---|---|---|
| below 48rem | tab bar at the bottom | one column, details in a sheet (`Detail.svelte`) |
| from 48rem | rail on the left with icons | one wider column |
| from 64rem | rail with words and the sub-pages | several columns, details in a pane beside the list |

`.page.wide`, `.columns` and `.split` in `app.css` do most of it; `lib/wide.ts` is the 64rem rule for code.

## Assets

- **Open Sans SemiBold** (`static/fonts/`), Steve Matteson, Apache-2.0 - copied from the game client.
- **Tabler Icons** (`src/lib/icons/`), tabler.io, MIT - the game client's set.
- **Cinzel** (`@fontsource/cinzel`), The Cinzel Project Authors, SIL Open Font License 1.1.
- **Leaflet** (`leaflet`), BSD-2-Clause.
- The logo (`static/img/`), the favicons and the app icons (`static/icons/`) are the repository's own, from
  `assets/brand/`, resized.
