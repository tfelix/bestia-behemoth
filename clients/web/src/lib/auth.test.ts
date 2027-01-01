import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const SESSION = { access_token: 'token', account_id: 7, expires_in: 900 };

function answers(...responses: (Response | Error)[]) {
	const fetched = vi.fn(async () => {
		const next = responses.shift() ?? new Response(null, { status: 500 });
		if (next instanceof Error) throw next;
		return next;
	});
	vi.stubGlobal('fetch', fetched);
	return fetched;
}

function status(code: number): Response {
	return new Response(null, { status: code });
}

describe('the session', () => {
	let auth: typeof import('./auth');

	beforeEach(async () => {
		vi.useFakeTimers();
		vi.stubGlobal('navigator', {});
		vi.resetModules();
		auth = await import('./auth');
	});

	afterEach(() => {
		vi.useRealTimers();
		vi.unstubAllGlobals();
	});

	it('is asked for again after a network failure and a server error', async () => {
		const fetched = answers(new TypeError('Failed to fetch'), status(502), Response.json(SESSION));

		const token = auth.accessToken();
		await vi.runAllTimersAsync();

		expect(await token).toBe('token');
		expect(fetched).toHaveBeenCalledTimes(3);
	});

	it.each([401, 403])('is over on a %i, which is not asked again', async (code) => {
		const fetched = answers(status(code));

		expect(await auth.accessToken()).toBeNull();
		expect(fetched).toHaveBeenCalledTimes(1);
	});

	it('is neither over nor renewed when no try is answered', async () => {
		const fetched = answers();

		const failure = auth.refresh().catch((e) => e);
		await vi.runAllTimersAsync();

		expect(await failure).toBeInstanceOf(auth.LoginError);
		expect(fetched).toHaveBeenCalledTimes(4);
	});

	it('goes on with a token that still holds while it cannot be renewed', async () => {
		answers(Response.json({ ...SESSION, expires_in: 25 }));
		await auth.refresh();

		const token = auth.accessToken();
		await vi.advanceTimersByTimeAsync(15_000);

		expect(await token).toBe('token');
	});

	it('is only ended by a logout the login server confirms', async () => {
		answers(status(204));
		expect(await auth.logout()).toBe(true);

		answers(status(500));
		expect(await auth.logout()).toBe(false);

		answers(new TypeError('Failed to fetch'));
		expect(await auth.logout()).toBe(false);
	});
});
