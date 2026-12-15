/// <reference types="vitest/config" />
import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';
import { defineConfig } from 'vite';

export default defineConfig({
	plugins: [
		// Every page is prerendered into build/, which a plain Apache host serves as-is.
		sveltekit({
			preprocess: vitePreprocess(),
			adapter: adapter(),
			// Apache answers any unknown path with 404.html, so its links to CSS and images must not be relative.
			paths: { relative: false }
		})
	],
	server: {
		port: 5174,
		strictPort: true
	},
	test: {
		include: ['src/**/*.test.ts']
	}
});
