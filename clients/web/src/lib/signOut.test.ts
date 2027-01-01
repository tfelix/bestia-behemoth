import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { sendJson } from '#lib/api/client.ts';
import { logout } from '#lib/auth.ts';
import { followSignOut, signOut } from './signOut';

vi.mock('#lib/auth.ts', () => ({ logout: vi.fn(), dropToken: vi.fn() }));
vi.mock('#lib/api/client.ts', () => ({ sendJson: vi.fn() }));

describe('signOut', () => {
	const unsubscribe = vi.fn();
	let stored: Record<string, string>;

	beforeEach(() => {
		vi.mocked(logout).mockReset().mockResolvedValue(true);
		vi.mocked(sendJson).mockReset().mockResolvedValue(undefined);
		unsubscribe.mockReset().mockResolvedValue(true);
		stored = { 'bestia.chat.5': '[]', 'bestia.chat.6': '[]', 'bestia.lastEventId': '1-0', 'bestia.chatFilter': 'off' };
		Object.defineProperty(stored, 'removeItem', { value: (key: string) => delete stored[key] });
		vi.stubGlobal('localStorage', stored);
		const subscription = { endpoint: 'https://push.test/1', unsubscribe };
		vi.stubGlobal('navigator', {
			serviceWorker: { getRegistration: async () => ({ pushManager: { getSubscription: async () => subscription } }) }
		});
	});

	afterEach(() => void vi.unstubAllGlobals());

	it('deletes the chat lines and the push subscription, and leaves the settings of the device', async () => {
		expect(await signOut()).toBe(true);

		expect(Object.keys(stored)).toEqual(['bestia.chatFilter']);
		expect(unsubscribe).toHaveBeenCalledOnce();
		expect(sendJson).toHaveBeenCalledWith('DELETE', '/v1/web-client/push/subscriptions', { endpoint: 'https://push.test/1' });
		expect(vi.mocked(sendJson).mock.invocationCallOrder[0]).toBeLessThan(vi.mocked(logout).mock.invocationCallOrder[0]);
	});

	it('gives the subscription up even when the api-server does not answer', async () => {
		vi.mocked(sendJson).mockRejectedValue(new Error('away'));

		expect(await signOut()).toBe(true);
		expect(unsubscribe).toHaveBeenCalledOnce();
	});

	it('is followed by the other tabs', () => {
		const listeners = new Set<(event: unknown) => void>();
		vi.stubGlobal('addEventListener', (_: string, listener: (event: unknown) => void) => listeners.add(listener));
		vi.stubGlobal('removeEventListener', (_: string, listener: (event: unknown) => void) => listeners.delete(listener));
		const unfollow = followSignOut();
		const tell = (event: unknown) => listeners.forEach((listener) => listener(event));

		tell({ key: 'bestia.lastEventId', newValue: '2-0' });
		expect(stored).toHaveProperty('bestia.chat.5');

		tell({ key: 'bestia.lastEventId', newValue: null });
		expect(Object.keys(stored)).toEqual(['bestia.chatFilter']);

		unfollow();
		expect(listeners.size).toBe(0);
	});

	it('says when the login server did not confirm it, with everything deleted', async () => {
		vi.mocked(logout).mockResolvedValue(false);

		expect(await signOut()).toBe(false);
		expect(Object.keys(stored)).toEqual(['bestia.chatFilter']);
	});
});
