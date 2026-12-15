# Bestia Website

The public site at bestia-game.net: the landing page and the blog. It is a SvelteKit app with the same tools as
`clients/web/`. Every page is rendered at build time and ships without JavaScript. The site loads nothing from
other servers and sets no cookies, so keep fonts and images in the repository (fonts come from `@fontsource`).

It needs Node 22+.

## Running it

```
npm install
npm run dev
```

The dev server runs on http://localhost:5174.

## Building and uploading

```
npm run build
```

This writes the whole site into `build/`. Upload the content of `build/` as-is to the web root of the Apache host.
It needs no server code and no rewrite rules: every page is an `index.html` in its own folder (`/blog/` is
`blog/index.html`). `build/.htaccess` points Apache at `404.html` for unknown paths.

`npm run preview` serves `build/` locally for a last look.

## Checks

`npm run check` (svelte-check), `npm test` (vitest) and `npm run build`. `npm run verify` runs all three, as
`./gradlew websiteCheck` does from the repository root.

## Blog posts

Add a markdown file `src/content/blog/YYYY-MM-DD-your-slug.md`. The part after the date becomes the URL
(`/blog/your-slug/`). Frontmatter:

```
---
title: Welcome to the Rift
date: 2026-09-20
tag: News
excerpt: One or two sentences for the post list and share previews.
cover: /og/bestia.jpg
---
```

`tag` is News, Release or Devlog. `cover` is optional: a share image under `static/`, ideally 1200x630.

## Assets

- **Cinzel** (`@fontsource/cinzel`), The Cinzel Project Authors, SIL Open Font License 1.1.
- **Lato** (`@fontsource/lato`), Łukasz Dziedzic, SIL Open Font License 1.1.
- The images in `src/lib/assets/` and `static/og/` are placeholder concept art from the first draft of the site.
