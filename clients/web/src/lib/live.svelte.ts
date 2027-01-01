import { accessToken, refresh } from '#lib/auth.ts';
import { backoffMillis } from '#lib/backoff.ts';
import { coalesced } from '#lib/coalesce.ts';

/** An event from the world, as the api-server relays it. */
export type LiveEvent = { id: string; type: string; data: Record<string, unknown> };

type Frame = { type: 'ready'; lastEventId: string } | { type: 'event'; event: LiveEvent };

/** Where this browser keeps the last event it saw. Signing out removes it. */
export const LAST_EVENT = 'bestia.lastEventId';
const TOKEN_EXPIRED = 4001;
const UNAUTHORIZED = 4000;

/**
 * The socket to the api-server: connected while signed in, reconnecting with backoff, and resuming from the
 * last event it saw, so a phone that slept through an event still hears about it on waking.
 */
class Live {
	connected = $state(false);
	/** The newest events, newest first, for the toasts and the feed. */
	recent = $state<LiveEvent[]>([]);

	private socket: WebSocket | null = null;
	private listeners = new Set<(event: LiveEvent) => void>();
	private resumeListeners = new Set<() => void>();
	private seen = new Set<string>();
	private failures = 0;
	private wasCutOff = false;
	private timer: ReturnType<typeof setTimeout> | undefined;
	private stopped = true;

	start(): void {
		if (!this.stopped) return;
		this.stopped = false;
		void this.open();
	}

	stop(): void {
		this.stopped = true;
		clearTimeout(this.timer);
		this.socket?.close();
		this.socket = null;
		this.connected = false;
	}

	/** Stops, and drops what was kept of the account's events. */
	forget(): void {
		this.stop();
		this.recent = [];
		this.seen.clear();
		localStorage.removeItem(LAST_EVENT);
	}

	/** Calls [listener] for every event from now on; returns the unsubscribe. */
	on(listener: (event: LiveEvent) => void): () => void {
		this.listeners.add(listener);
		return () => this.listeners.delete(listener);
	}

	/** Calls [listener] after every reconnect: the stream is short, so its replay may lack some of what was missed. */
	onResume(listener: () => void): () => void {
		this.resumeListeners.add(listener);
		return () => this.resumeListeners.delete(listener);
	}

	/** Calls [reload] soon after events that [touches] accepts and after a reconnect, once for many together. */
	keepFresh(touches: (event: LiveEvent) => boolean, reload: () => unknown): () => void {
		const soon = coalesced(reload);
		const offEvents = this.on((event) => touches(event) && soon.request());
		const offResume = this.onResume(soon.request);
		return () => {
			offEvents();
			offResume();
			soon.cancel();
		};
	}

	private async open(): Promise<void> {
		let token: string | null;
		try {
			token = await accessToken();
		} catch {
			this.retry();
			return;
		}
		if (!token || this.stopped || this.socket) return;

		const url = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/v1/web-client/ws`;
		const socket = new WebSocket(url);
		this.socket = socket;

		socket.onopen = () => {
			socket.send(JSON.stringify({ type: 'auth', token, lastEventId: localStorage.getItem(LAST_EVENT) }));
		};
		socket.onmessage = (message) => this.receive(JSON.parse(message.data) as Frame);
		socket.onclose = (closed) => {
			if (this.stopped || this.socket !== socket) return;
			this.socket = null;
			this.connected = false;
			if (closed.code === UNAUTHORIZED) {
				refresh().then(
					(session) => session && this.retry(),
					() => this.retry()
				);
			} else if (closed.code === TOKEN_EXPIRED) {
				this.retry(0);
			} else {
				this.retry();
			}
		};
	}

	private receive(frame: Frame): void {
		if (frame.type === 'ready') {
			this.connected = true;
			this.failures = 0;
			localStorage.setItem(LAST_EVENT, frame.lastEventId);
			if (this.wasCutOff) for (const listener of this.resumeListeners) listener();
			this.wasCutOff = false;
			return;
		}

		const event = frame.event;
		// A reconnect replays what the stream holds since the last id, and can overlap with what arrives live.
		if (this.seen.has(event.id)) return;
		this.seen.add(event.id);
		localStorage.setItem(LAST_EVENT, event.id);

		this.recent = [event, ...this.recent].slice(0, 50);
		for (const listener of this.listeners) listener(event);
	}

	private retry(delayMs?: number): void {
		if (this.stopped) return;
		this.wasCutOff = true;
		this.failures++;
		clearTimeout(this.timer);
		this.timer = setTimeout(() => void this.open(), delayMs ?? backoffMillis(this.failures));
	}
}

export const live = new Live();
