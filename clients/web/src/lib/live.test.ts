import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { accessToken, refresh } from '#lib/auth.ts';

vi.mock('#lib/auth.ts', () => ({ accessToken: vi.fn(), refresh: vi.fn() }));

class FakeSocket {
	static opened: FakeSocket[] = [];
	onopen?: () => void;
	onmessage?: (message: { data: string }) => void;
	onclose?: (closed: { code: number }) => void;
	send = vi.fn();
	close = vi.fn();

	constructor() {
		FakeSocket.opened.push(this);
	}

	receive(frame: unknown) {
		this.onmessage?.({ data: JSON.stringify(frame) });
	}

	event(id: string, type = 'Presence') {
		this.receive({ type: 'event', event: { id, type, data: {} } });
	}
}

const READY = { type: 'ready', lastEventId: '9-0' };

describe('live', () => {
	let live: typeof import('./live.svelte').live;
	let stored: Map<string, string>;

	beforeEach(async () => {
		vi.useFakeTimers();
		vi.mocked(accessToken).mockReset().mockResolvedValue('token');
		vi.mocked(refresh).mockReset();
		FakeSocket.opened = [];
		stored = new Map();
		vi.stubGlobal('WebSocket', FakeSocket);
		vi.stubGlobal('location', { protocol: 'https:', host: 'app.test' });
		vi.stubGlobal('localStorage', {
			getItem: (key: string) => stored.get(key) ?? null,
			setItem: (key: string, value: string) => stored.set(key, value),
			removeItem: (key: string) => stored.delete(key)
		});
		vi.resetModules();
		live = (await import('./live.svelte')).live;
	});

	afterEach(() => {
		live.stop();
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	async function connected(): Promise<FakeSocket> {
		live.start();
		await vi.advanceTimersByTimeAsync(0);
		const socket = FakeSocket.opened[0];
		socket.receive(READY);
		return socket;
	}

	it('reloads once for the events of a replay', async () => {
		const reload = vi.fn();
		live.keepFresh((event) => event.type === 'Presence', reload);
		const socket = await connected();
		await vi.advanceTimersByTimeAsync(2_000);
		expect(reload).not.toHaveBeenCalled();

		socket.event('1-0');
		socket.event('2-0');
		socket.event('3-0', 'ChatLine');
		await vi.advanceTimersByTimeAsync(2_000);

		expect(reload).toHaveBeenCalledTimes(1);
	});

	it('reloads after a reconnect, even when nothing is replayed', async () => {
		const reload = vi.fn();
		live.keepFresh(() => false, reload);
		(await connected()).onclose?.({ code: 1006 });
		await vi.advanceTimersByTimeAsync(2_000);
		expect(FakeSocket.opened).toHaveLength(2);

		FakeSocket.opened[1].receive(READY);
		await vi.advanceTimersByTimeAsync(2_000);

		expect(reload).toHaveBeenCalledTimes(1);
	});

	it('leaves a page alone that has unsubscribed', async () => {
		const reload = vi.fn();
		const unsubscribe = live.keepFresh(() => true, reload);
		const socket = await connected();

		socket.event('1-0');
		unsubscribe();
		await vi.advanceTimersByTimeAsync(2_000);

		expect(reload).not.toHaveBeenCalled();
	});

	it('tries again when the login server cannot be asked for a token', async () => {
		vi.mocked(accessToken).mockRejectedValueOnce(new Error('away'));
		live.start();
		await vi.advanceTimersByTimeAsync(0);
		expect(FakeSocket.opened).toHaveLength(0);

		await vi.advanceTimersByTimeAsync(2_000);

		expect(FakeSocket.opened).toHaveLength(1);
	});

	it('stays closed once stopped', async () => {
		(await connected()).onclose?.({ code: 1006 });
		live.stop();
		await vi.advanceTimersByTimeAsync(60_000);

		expect(FakeSocket.opened).toHaveLength(1);
	});

	it('forgets the events of the account', async () => {
		const socket = await connected();
		socket.event('1-0');
		expect(live.recent).toHaveLength(1);

		live.forget();

		expect(live.recent).toEqual([]);
		expect(stored.size).toBe(0);
	});
});
