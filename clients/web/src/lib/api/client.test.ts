import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { sendOnce } from './client';

vi.mock('#lib/auth.ts', () => ({ accessToken: async () => 'token', refresh: async () => null }));

const PATH = '/v1/web-client/masters/5/parcels/send';

describe('sendOnce', () => {
	let keys: (string | null)[];
	let next: number | 'offline';

	beforeEach(() => {
		keys = [];
		next = 204;
		vi.stubGlobal('fetch', async (_: string, init: RequestInit) => {
			keys.push(new Headers(init.headers).get('Idempotency-Key'));
			if (next === 'offline') throw new TypeError('Failed to fetch');
			return new Response(null, { status: next });
		});
	});

	afterEach(() => void vi.unstubAllGlobals());

	async function send(body: unknown, answer: number | 'offline') {
		next = answer;
		await sendOnce('POST', PATH, body).catch(() => {});
	}

	it.each([504, 503, 'offline'] as const)('keeps the key of a request that got no clear answer (%s)', async (answer) => {
		await send({ gold: 1 }, answer);
		await send({ gold: 1 }, 204);

		expect(keys[1]).toBe(keys[0]);
	});

	it('gives a corrected request a key of its own', async () => {
		await send({ gold: 1 }, 504);
		await send({ gold: 2 }, 204);

		expect(keys[1]).not.toBe(keys[0]);
	});

	it('treats a request as new after another one took its place', async () => {
		await send({ gold: 1 }, 504);
		await send({ gold: 2 }, 204);
		await send({ gold: 1 }, 204);

		expect(new Set(keys).size).toBe(3);
	});

	it.each([204, 422])('gives the same request a new key after a clear answer (%i)', async (answer) => {
		await send({ gold: 1 }, answer);
		await send({ gold: 1 }, 204);

		expect(keys[1]).not.toBe(keys[0]);
	});
});
