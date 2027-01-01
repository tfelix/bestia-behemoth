import { accessToken, refresh } from '#lib/auth.ts';

export class ApiError extends Error {
	constructor(
		readonly status: number,
		message: string
	) {
		super(message);
	}
}

/** Signed out: the app should go to the login page. */
export class SignedOut extends ApiError {
	constructor() {
		super(401, 'Signed out');
	}
}

/**
 * A call to the api-server as the signed-in account. A 401 is answered once with a refresh and a retry, since
 * the token may have expired on the way; a second 401 means the session itself is over.
 */
export async function call(path: string, init: RequestInit = {}): Promise<Response> {
	const token = await accessToken();
	if (!token) throw new SignedOut();

	let response = await fetch(path, withToken(init, token));
	if (response.status === 401) {
		const renewed = await refresh();
		if (!renewed) throw new SignedOut();
		response = await fetch(path, withToken(init, renewed.token));
		if (response.status === 401) throw new SignedOut();
	}
	return response;
}

export async function getJson<T>(path: string): Promise<T> {
	const response = await call(path);
	if (!response.ok) throw new ApiError(response.status, messageFor(response.status));
	return (await response.json()) as T;
}

export async function sendJson<T>(method: string, path: string, body: unknown, headers: Record<string, string> = {}): Promise<T> {
	const response = await call(path, {
		method,
		headers: { 'Content-Type': 'application/json', ...headers },
		body: JSON.stringify(body)
	});
	if (!response.ok) throw new ApiError(response.status, messageFor(response.status));
	const text = await response.text();
	return (text ? JSON.parse(text) : undefined) as T;
}

/** By path, the last request nobody knows the outcome of, and the key it was sent with. */
const unanswered = new Map<string, { content: string; key: string }>();

/**
 * [sendJson] for a write that must not happen twice. A request that got no clear answer carries the same
 * Idempotency-Key when it is sent again, so the zone answers it with the first outcome. A changed request is a new one,
 * and so is one after a clear answer, a refusal included.
 */
export async function sendOnce<T>(method: string, path: string, body: unknown): Promise<T> {
	const content = JSON.stringify([method, body]);
	const before = unanswered.get(path);
	const request = before?.content === content ? before : { content, key: crypto.randomUUID() };
	unanswered.set(path, request);

	const settle = () => unanswered.get(path) === request && unanswered.delete(path);
	try {
		const answer = await sendJson<T>(method, path, body, { 'Idempotency-Key': request.key });
		settle();
		return answer;
	} catch (e) {
		if (e instanceof ApiError && e.status < 500) settle();
		throw e;
	}
}

function withToken(init: RequestInit, token: string): RequestInit {
	const headers = new Headers(init.headers);
	headers.set('Authorization', `Bearer ${token}`);
	return { ...init, headers };
}

export function messageFor(status: number): string {
	switch (status) {
		case 404:
			return 'Not found - or not yours.';
		case 429:
			return 'Too many requests. Wait a moment.';
		case 503:
			return 'The world is busy or asleep. Try again shortly.';
		case 504:
			return 'The world did not answer in time.';
		default:
			return `Something went wrong (${status}).`;
	}
}
