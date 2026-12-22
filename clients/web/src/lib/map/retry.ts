import { SignedOut } from '#lib/api/client.ts';

/** Tries per request, the first included. The map comes back later to what is still missing after them. */
export const MAX_ATTEMPTS = 5;

const MAX_DELAY_MILLIS = 60_000;

/**
 * A failure worth asking again about: the account is over its request budget, or the world is busy, asleep or
 * slow to answer. A 404 is not one, it is the answer "nothing charted here".
 */
export function isTransient(status: number): boolean {
	return status === 429 || status === 502 || status === 503 || status === 504;
}

/**
 * How long to wait before retry number [attempt] (1 is the first). The server's Retry-After wins when it sent
 * one, since asking sooner only spends more of the budget it is refusing; otherwise 1 s, 2 s, 4 s and so on.
 * [jitter], in [0, 1), spreads out the tiles that failed together so they do not all come back in one burst.
 */
export function retryDelayMillis(attempt: number, retryAfter: string | null, jitter = Math.random()): number {
	const seconds = retryAfter === null || retryAfter.trim() === '' ? NaN : Number(retryAfter);
	const base = Number.isFinite(seconds) && seconds >= 0 ? seconds * 1000 : 1000 * 2 ** (attempt - 1);
	return Math.min(base, MAX_DELAY_MILLIS) + Math.floor(jitter * 1000);
}

/**
 * What [read] makes of [ask]'s first answer that is not a passing failure. Undefined when [signal] aborted, the
 * session is over, or [MAX_ATTEMPTS] went by without one.
 */
export async function askPatiently<T>(
	ask: () => Promise<Response>,
	read: (response: Response) => Promise<T>,
	signal: AbortSignal,
	wait: (millis: number, signal: AbortSignal) => Promise<void> = sleep
): Promise<T | undefined> {
	for (let attempt = 1; ; attempt++) {
		let retryAfter: string | null = null;
		try {
			const response = await ask();
			if (!isTransient(response.status)) return await read(response);
			retryAfter = response.headers.get('Retry-After');
		} catch (e) {
			if (signal.aborted || e instanceof SignedOut) return undefined;
		}

		if (attempt >= MAX_ATTEMPTS) return undefined;
		await wait(retryDelayMillis(attempt, retryAfter), signal);
		if (signal.aborted) return undefined;
	}
}

/** Resolves after [millis], or at once when [signal] aborts. */
function sleep(millis: number, signal: AbortSignal): Promise<void> {
	return new Promise((resolve) => {
		const timer = setTimeout(resolve, millis);
		signal.addEventListener(
			'abort',
			() => {
				clearTimeout(timer);
				resolve();
			},
			{ once: true }
		);
	});
}
