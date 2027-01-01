/// <reference types="vitest/config" />
import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineConfig, type Plugin } from 'vite';
import { gameArt } from './gameArt.ts';
import { parseCsv } from './src/lib/csv.ts';

const LOCALIZATION = fileURLToPath(new URL('../godot/src/Localization/', import.meta.url));
const NAMES_MODULE = 'virtual:bestia-names';
const DESCRIPTIONS_MODULE = 'virtual:bestia-descriptions';
const WORD_LISTS = fileURLToPath(new URL('../../libs/shared/src/main/resources/wordfilter/', import.meta.url));
const WORD_LISTS_MODULE = 'virtual:bestia-word-lists';

/**
 * The English names of items, bestias and biomes, from the game client's own translation tables, so the app and the
 * game never disagree on what a thing is called. Read at build time; the server only ever sends identifiers. The
 * descriptions of items and bestias are a module of their own, for the pages that show them.
 */
function bestiaNames(): Plugin {
	return {
		name: 'bestia-names',
		resolveId(id) {
			return id === NAMES_MODULE || id === DESCRIPTIONS_MODULE ? '\0' + id : null;
		},
		load(id) {
			const isDescriptions = id === '\0' + DESCRIPTIONS_MODULE;
			if (id !== '\0' + NAMES_MODULE && !isDescriptions) return null;

			const texts: Record<string, string> = {};
			// general.csv is the client's UI text, of which only these are shown here.
			const tables: [string, string[]][] = [
				['items.csv', ['']],
				['bestias.csv', ['']],
				['general.csv', ['BIOME_', 'WEATHER_KIND_', 'DOOM_', 'WORLD_END_', 'REBIRTH_', 'ORDER_BADGE_', 'COVENANT_', 'QUEST_', 'SERVICE_']]
			];
			for (const [table, wanted] of tables) {
				const path = LOCALIZATION + table;
				this.addWatchFile(path);
				for (const [key, english] of parseCsv(readFileSync(path, 'utf8')).slice(1)) {
					const isDescription = table !== 'general.csv' && key?.endsWith('_DESC');
					if (key && isDescription === isDescriptions && wanted.some((prefix) => key.startsWith(prefix)) && english) texts[key] = english;
				}
			}
			return `export default ${JSON.stringify(texts)};`;
		}
	};
}

/**
 * The server's word lists, so the app masks chat with the very words the server refuses in names. Read at build
 * time: a list change ships with the next build, like a change to the game client.
 */
function wordLists(): Plugin {
	return {
		name: 'bestia-word-lists',
		resolveId(id) {
			return id === WORD_LISTS_MODULE ? '\0' + WORD_LISTS_MODULE : null;
		},
		load(id) {
			if (id !== '\0' + WORD_LISTS_MODULE) return null;

			const lists: Record<string, string> = {};
			for (const name of ['contains', 'words', 'allow', 'reserved']) {
				const path = WORD_LISTS + name + '.txt';
				this.addWatchFile(path);
				lists[name] = readFileSync(path, 'utf8');
			}
			return `export default ${JSON.stringify(lists)};`;
		}
	};
}

/**
 * What the page may load: only its own origin's files. Map tiles are `blob:` pictures, small icons are inlined as
 * `data:`, and SvelteKit and Leaflet write `style` attributes. SvelteKit adds the hash of its inline script. The
 * policy goes out as a meta tag, where `frame-ancestors` has no effect: that one is the proxy's to send.
 */
const CSP = {
	'default-src': ['none'],
	'script-src': ['self'],
	'style-src': ['self'],
	'style-src-attr': ['unsafe-inline'],
	'img-src': ['self', 'blob:', 'data:'],
	'font-src': ['self'],
	'connect-src': ['self'],
	'manifest-src': ['self'],
	'worker-src': ['self'],
	'base-uri': ['none'],
	'form-action': ['self']
} satisfies NonNullable<NonNullable<Parameters<typeof sveltekit>[0]>['csp']>['directives'];

// The dev server stands in for the production proxy: one origin for the app, the login server and the
// api-server, so no request is cross-origin and the refresh cookie is first-party. IPv4 literals, because
// `localhost` may resolve to ::1 where the servers are not listening.
export default defineConfig({
	plugins: [
		// A single-page app: every route renders in the browser, and the static host answers every path with
		// index.html. The service worker is SvelteKit's own (src/service-worker.ts).
		sveltekit({
			preprocess: vitePreprocess(),
			adapter: adapter({ fallback: 'index.html' }),
			csp: { mode: 'hash', directives: CSP }
		}),
		bestiaNames(),
		gameArt(),
		wordLists()
	],
	server: {
		// The pictures are the game client's own files, read from beside this app.
		fs: { allow: ['.', '../godot/src/Game'] },
		port: 5173,
		strictPort: true,
		proxy: {
			'/api/v1/auth': 'http://127.0.0.1:8080',
			'/v1/web-client/ws': { target: 'ws://127.0.0.1:8095', ws: true },
			'/v1/web-client': 'http://127.0.0.1:8095'
		}
	},
	test: {
		include: ['src/**/*.test.ts']
	}
});
