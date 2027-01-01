import { dropToken, logout } from '#lib/auth.ts';
import { chat } from '#lib/chat.svelte.ts';
import { LAST_EVENT, live } from '#lib/live.svelte.ts';
import { forgetPush } from '#lib/push.ts';

/**
 * Signs this device out and deletes what it kept of the account: chat lines and the push subscription. False when the
 * login server did not confirm it, so this browser may still be signed in.
 */
export async function signOut(): Promise<boolean> {
	live.forget();
	chat.forget();
	// Needs the token that the logout ends.
	await forgetPush().catch(() => {});
	return logout();
}

/** Another tab signed out: this one forgets too, or its next chat line would be stored again. */
export function followSignOut(): () => void {
	const listener = (event: StorageEvent) => {
		if (event.key !== LAST_EVENT || event.newValue !== null) return;
		live.forget();
		chat.forget();
		dropToken();
	};
	addEventListener('storage', listener);
	return () => removeEventListener('storage', listener);
}
