/// <reference types="vitest/config" />
import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineConfig, type Plugin } from 'vite';
import { parseCsv } from './src/lib/csv.ts';

const LOCALIZATION = fileURLToPath(new URL('../godot/src/Localization/', import.meta.url));
const NAMES_MODULE = 'virtual:bestia-names';
const WORD_LISTS = fileURLToPath(new URL('../../libs/shared/src/main/resources/wordfilter/', import.meta.url));
const WORD_LISTS_MODULE = 'virtual:bestia-word-lists';

/**
 * The English names of items, bestias and biomes, from the game client's own translation tables, so the app and the
 * game never disagree on what a thing is called. Read at build time; the server only ever sends identifiers.
 */
function bestiaNames(): Plugin {
	return {
		name: 'bestia-names',
		resolveId(id) {
			return id === NAMES_MODULE ? '\0' + NAMES_MODULE : null;
		},
		load(id) {
			if (id !== '\0' + NAMES_MODULE) return null;

			const names: Record<string, string> = {};
			// general.csv is the client's UI text; only biome and weather names, the world's end, the Covenant and quest titles are wanted.
			const tables: [string, string[]][] = [
				['items.csv', ['']],
				['bestias.csv', ['']],
				['general.csv', ['BIOME_', 'WEATHER_KIND_', 'DOOM_', 'WORLD_END_', 'REBIRTH_', 'ORDER_BADGE_', 'COVENANT_', 'QUEST_']]
			];
			for (const [table, wanted] of tables) {
				const path = LOCALIZATION + table;
				this.addWatchFile(path);
				for (const [key, english] of parseCsv(readFileSync(path, 'utf8')).slice(1)) {
					if (key && wanted.some((prefix) => key.startsWith(prefix)) && english) names[key] = english;
				}
			}
			return `export default ${JSON.stringify(names)};`;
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

// The dev server stands in for the production proxy: one origin for the app, the login server and the
// api-server, so no request is cross-origin and the refresh cookie is first-party. IPv4 literals, because
// `localhost` may resolve to ::1 where the servers are not listening.
export default defineConfig({
	plugins: [
		// A single-page app: every route renders in the browser, and the static host answers every path with
		// index.html. The service worker is SvelteKit's own (src/service-worker.ts).
		sveltekit({
			preprocess: vitePreprocess(),
			adapter: adapter({ fallback: 'index.html' })
		}),
		bestiaNames(),
		wordLists()
	],
	server: {
		// The bestia portraits are the game client's own files, imported from beside this app.
		fs: { allow: ['.', '../godot/src/Game/Bestia'] },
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
