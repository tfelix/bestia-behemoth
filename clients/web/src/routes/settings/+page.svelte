<script lang="ts">
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { call, getJson, sendJson } from '#lib/api/client.ts';
	import { chatFilter, setChatFilter } from '#lib/chatFilter.svelte.ts';
	import type { Preferences } from '#lib/api/model.ts';
	import { startLogin } from '#lib/auth.ts';
	import { gmAccess, isAnyGm } from '#lib/gm.ts';
	import { guarded } from '#lib/guard.ts';
	import { live } from '#lib/live.svelte.ts';
	import { signOut } from '#lib/signOut.ts';
	import { version } from '../../../package.json';
	import { currentSubscription, disablePush, enablePush, isInstalled, pushUnavailableReason } from '#lib/push.ts';

	let prefs = $state<Preferences | null>(null);
	let pushOn = $state(false);
	let unavailable = $state<string | null>(null);
	let busy = $state(false);
	let note = $state<string | null>(null);
	let signOutFailure = $state<string | null>(null);
	let isGm = $state(false);

	onMount(async () => {
		// Not being a GM, or the login server being away, only leaves the link out.
		void gmAccess()
			.then((access) => (isGm = isAnyGm(access)))
			.catch(() => {});
		unavailable = pushUnavailableReason();
		if (!unavailable) pushOn = (await currentSubscription()) !== null;
		prefs = await guarded(() => getJson<Preferences>('/v1/web-client/push/preferences'));
	});

	async function togglePush() {
		busy = true;
		note = null;
		try {
			if (pushOn) {
				await guarded(disablePush);
				pushOn = false;
			} else {
				await guarded(enablePush);
				pushOn = true;
			}
		} catch (e) {
			note = e instanceof Error ? e.message : String(e);
		} finally {
			busy = false;
		}
	}

	async function save() {
		if (!prefs) return;
		const quiet = prefs.quietFrom && prefs.quietTo;
		prefs = await guarded(() =>
			sendJson<Preferences>('PUT', '/v1/web-client/push/preferences', {
				...prefs,
				quietFrom: quiet ? prefs!.quietFrom : null,
				quietTo: quiet ? prefs!.quietTo : null,
				timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
			})
		);
		note = 'Saved.';
	}

	async function test() {
		await guarded(() => call('/v1/web-client/push/test', { method: 'POST' }));
		note = 'Sent - it should arrive in a moment.';
	}

	async function manageAccount() {
		busy = true;
		note = null;
		try {
			live.stop();
			await startLogin('MANAGE', '/settings');
		} catch (e) {
			note = e instanceof Error ? e.message : String(e);
			busy = false;
		}
	}

	async function leave() {
		busy = true;
		signOutFailure = null;
		if (await signOut()) {
			await goto('/login', { replaceState: true });
			return;
		}
		signOutFailure = 'The login server did not answer, so this device may still be signed in. Try again.';
		pushOn = false;
		busy = false;
	}
</script>

<main class="page wide">
	<header class="top">
		<a href="/masters" class="back">‹ Masters</a>
		<h1>Settings</h1>
	</header>

	<div class="columns">
		<section class="panel rise">
			<h2>Notifications</h2>
			{#if unavailable}
				<p class="muted">{unavailable}</p>
			{:else}
				<p class="muted">Sent only while you are not in the game, and at most a few an hour.</p>
				<div class="row">
					<button class="btn" class:primary={!pushOn} disabled={busy} onclick={togglePush}>
						{pushOn ? 'Turn off on this device' : 'Turn on for this device'}
					</button>
					{#if pushOn}<button class="btn" onclick={test}>Send a test</button>{/if}
				</div>
			{/if}

			{#if prefs}
				<fieldset>
					<legend class="label">Tell me when</legend>
					<label><input type="checkbox" bind:checked={prefs.homeFell} onchange={save} /> my home town falls</label>
					<label><input type="checkbox" bind:checked={prefs.bestiaDied} onchange={save} /> a Bestia is killed while I am away</label>
					<label><input type="checkbox" bind:checked={prefs.constructionDone} onchange={save} /> a construction is finished</label>
					<label><input type="checkbox" bind:checked={prefs.journeyEnded} onchange={save} /> a Bestia I sent off arrives, or gets stuck</label>
					<label><input type="checkbox" bind:checked={prefs.letterArrived} onchange={save} /> a letter arrives</label>
					<label><input type="checkbox" bind:checked={prefs.parcelArrived} onchange={save} /> a parcel arrives</label>
					<label
						><input type="checkbox" bind:checked={prefs.bestiaStopped} onchange={save} /> a Bestia stops working, or finishes a queue</label
					>
					<label><input type="checkbox" bind:checked={prefs.bestiaAttacked} onchange={save} /> a Bestia is attacked, or retreats</label>
				</fieldset>
				<fieldset>
					<legend class="label">Quiet hours</legend>
					<div class="row">
						<input type="time" bind:value={prefs.quietFrom} onchange={save} aria-label="Quiet from" />
						<span class="muted">to</span>
						<input type="time" bind:value={prefs.quietTo} onchange={save} aria-label="Quiet until" />
					</div>
				</fieldset>
			{/if}
			{#if note}<p class="muted">{note}</p>{/if}
		</section>

		<section class="panel rise">
			<h2>Chat</h2>
			<p class="muted">On this device only. The game has its own switch, under Settings, Chat.</p>
			<fieldset>
				<label
					><input type="checkbox" checked={chatFilter.on} onchange={(e) => setChatFilter(e.currentTarget.checked)} /> mask bad words in chat,
					letters and the guild message</label
				>
			</fieldset>
		</section>

		{#if !isInstalled()}
			<section class="panel rise">
				<h2>Install</h2>
				<p class="muted">
					Add Bestia to your Home Screen to open it like an app. On Android, use the browser menu's "Install app"; on
					iPhone, Share and then "Add to Home Screen".
				</p>
			</section>
		{/if}

		<section class="panel rise">
			<h2>Account security</h2>
			<p class="muted">
				Your passkeys, your recovery code, and recent sign-ins. Opens the sign-in page, which asks for your passkey
				first.
			</p>
			<div class="row">
				<button class="btn" disabled={busy} onclick={manageAccount}>Manage passkeys and recovery</button>
			</div>
		</section>

		{#if isGm}
			<section class="panel rise">
				<h2>Game master</h2>
				<p class="muted">Bug reports from players, and kicking or banning an account.</p>
				<div class="row"><a class="btn" href="/gm">Open the GM tools</a></div>
			</section>
		{/if}

		<section class="panel rise">
			<button class="btn" disabled={busy} onclick={leave}>Sign out on this device</button>
			{#if signOutFailure}<p class="alert">{signOutFailure}</p>{/if}
		</section>
	</div>

	<p class="muted">Version {version}</p>
</main>

<style>
	.top {
		display: grid;
		gap: 0.3rem;
		margin-bottom: 1rem;
	}

	.back {
		font-family: var(--label);
		font-weight: 600;
		color: var(--muted);
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.6rem;
		margin: 0.6rem 0;
	}

	fieldset {
		display: grid;
		gap: 0.45rem;
		margin: 1rem 0 0;
		padding: 0;
		border: 0;
	}

	input[type='checkbox'] {
		accent-color: var(--accent);
	}

	input[type='time'] {
		padding: 0.4rem 0.5rem;
		border: 1px solid var(--edge);
		border-radius: 0.4rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}
</style>
