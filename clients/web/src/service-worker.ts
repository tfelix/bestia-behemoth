/// <reference types="@sveltejs/kit" />
/// <reference no-default-lib="true"/>
/// <reference lib="esnext" />
/// <reference lib="webworker" />

/**
 * The app's own files, cached so it opens without a network; and the notifications. API answers are not cached
 * here: they belong to one account, and a shared device must not show the last player's Masters to the next.
 */
import { version } from '$app/env';
import { assets, immutable } from '$app/manifest';

const worker = self as unknown as ServiceWorkerGlobalScope;
const SHELL = `shell-${version}`;
/** The game's pictures seen so far. Their names carry a content hash, so they outlive a new build. */
const PICTURES = 'pictures';

// The manifest's paths are relative to the base path, which is where this worker's scope starts.
const pathOf = (file: { path: string }) => new URL(file.path, worker.registration.scope).pathname;
const isPicture = (path: string) => /\.(png|jpg)$/.test(path);
const built = immutable.map(pathOf);

const ASSETS = new Set([...built.filter((path) => !isPicture(path)), ...assets.map(pathOf)]);
/** Over a thousand files, so they are cached as they are shown rather than all at install. */
const pictures = new Set(built.filter(isPicture));

worker.addEventListener('install', (event) => {
	event.waitUntil(
		caches
			.open(SHELL)
			.then((cache) => cache.addAll([...ASSETS, '/']))
			.then(() => worker.skipWaiting())
	);
});

worker.addEventListener('activate', (event) => {
	event.waitUntil(
		caches
			.keys()
			.then((keys) => Promise.all(keys.filter((k) => k !== SHELL && k !== PICTURES).map((k) => caches.delete(k))))
			.then(dropOldPictures)
			.then(() => worker.clients.claim())
	);
});

async function dropOldPictures(): Promise<void> {
	const cache = await caches.open(PICTURES);
	const old = (await cache.keys()).filter((request) => !pictures.has(new URL(request.url).pathname));
	await Promise.all(old.map((request) => cache.delete(request)));
}

async function picture(request: Request): Promise<Response> {
	const cache = await caches.open(PICTURES);
	const hit = await cache.match(request);
	if (hit) return hit;

	const response = await fetch(request);
	// A full disk must not cost the picture that has just arrived.
	if (response.ok) void cache.put(request, response.clone()).catch(() => {});
	return response;
}

worker.addEventListener('fetch', (event) => {
	const request = event.request;
	const url = new URL(request.url);
	if (request.method !== 'GET' || url.origin !== location.origin) return;
	if (url.pathname.startsWith('/v1/') || url.pathname.startsWith('/api/')) return;

	// Every route is the same single page, so a navigation offline gets the cached shell.
	if (request.mode === 'navigate') {
		event.respondWith(fetch(request).catch(async () => (await caches.match('/')) ?? Response.error()));
		return;
	}

	if (pictures.has(url.pathname)) event.respondWith(picture(request));
	else if (ASSETS.has(url.pathname)) event.respondWith(caches.match(url.pathname).then((hit) => hit ?? fetch(request)));
});

type Payload = { title: string; body: string; url: string; tag: string };

worker.addEventListener('push', (event) => {
	const payload = (event.data?.json() ?? { title: 'Bestia', body: '', url: '/', tag: 'bestia' }) as Payload;

	event.waitUntil(
		worker.registration.showNotification(payload.title, {
			body: payload.body,
			tag: payload.tag,
			icon: '/icons/icon-192.png',
			badge: '/icons/icon-192.png',
			data: { url: payload.url }
		})
	);
});

worker.addEventListener('notificationclick', (event) => {
	event.notification.close();
	const url = (event.notification.data as { url?: string } | null)?.url ?? '/';

	event.waitUntil(
		worker.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(async (windows) => {
			const open = windows[0] as WindowClient | undefined;
			if (open) {
				await open.focus();
				await open.navigate(url);
				return;
			}
			await worker.clients.openWindow(url);
		})
	);
});
