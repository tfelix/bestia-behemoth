import { describe, expect, it } from 'vitest';
import { askPatiently, isTransient, MAX_ATTEMPTS, retryDelayMillis } from './retry';

describe('which failures are asked again', () => {
	it('retries over-budget and busy-world answers', () => {
		for (const status of [429, 502, 503, 504]) expect(isTransient(status)).toBe(true);
	});

	it('does not retry uncharted ground or a refused request', () => {
		for (const status of [400, 401, 403, 404, 500]) expect(isTransient(status)).toBe(false);
	});
});

describe('retry delay', () => {
	it('doubles from one second without a Retry-After', () => {
		expect(retryDelayMillis(1, null, 0)).toBe(1000);
		expect(retryDelayMillis(2, null, 0)).toBe(2000);
		expect(retryDelayMillis(4, null, 0)).toBe(8000);
	});

	it('waits as long as the server asked', () => {
		expect(retryDelayMillis(1, '60', 0)).toBe(60_000);
		expect(retryDelayMillis(3, '5', 0)).toBe(5000);
	});

	it('falls back to the backoff on a Retry-After it cannot read', () => {
		expect(retryDelayMillis(2, 'Wed, 21 Oct 2026 07:28:00 GMT', 0)).toBe(2000);
		expect(retryDelayMillis(2, '', 0)).toBe(2000);
	});

	it('never waits more than a minute, and adds up to a second of jitter', () => {
		expect(retryDelayMillis(1, '3600', 0)).toBe(60_000);
		expect(retryDelayMillis(1, null, 0.5)).toBe(1500);
		expect(retryDelayMillis(1, null, 0.999)).toBe(1999);
	});
});

describe('askPatiently', () => {
	const status = (code: number, headers?: Record<string, string>) => new Response(null, { status: code, headers });
	const read = async (response: Response) => response.status;
	const live = new AbortController().signal;

	it('asks again after a passing failure and reads the first real answer', async () => {
		const answers = [status(429, { 'Retry-After': '7' }), status(503), status(404)];
		const waits: number[] = [];
		const answer = await askPatiently(async () => answers.shift()!, read, live, async (millis) => void waits.push(millis));

		expect(answer).toBe(404);
		expect(waits).toHaveLength(2);
		expect(waits[0]).toBeGreaterThanOrEqual(7000);
	});

	it('asks again when the connection failed, but not for ever', async () => {
		let asked = 0;
		const answer = await askPatiently(
			async () => {
				asked++;
				throw new TypeError('offline');
			},
			read,
			live,
			async () => {}
		);
		expect(answer).toBeUndefined();
		expect(asked).toBe(MAX_ATTEMPTS);
	});

	it('stops when nobody wants the answer any more', async () => {
		const request = new AbortController();
		let asked = 0;
		const answer = await askPatiently(
			async () => {
				asked++;
				return status(503);
			},
			read,
			request.signal,
			async () => request.abort()
		);
		expect(answer).toBeUndefined();
		expect(asked).toBe(1);
	});
});
