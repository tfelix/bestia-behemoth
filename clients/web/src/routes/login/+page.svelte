<script lang="ts">
	import { startLogin } from '#lib/auth.ts';
	import { isInstalled, isIos } from '#lib/push.ts';

	let busy = $state(false);
	let failure = $state<string | null>(null);
	const iosBrowser = isIos() && !isInstalled();

	async function go(intent: 'LOGIN' | 'REGISTER') {
		busy = true;
		failure = null;
		try {
			await startLogin(intent);
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
			busy = false;
		}
	}
</script>

<main class="page login">
	<h1 class="logo"><img src="/img/wordmark.webp" alt="Bestia" width="800" height="267" /></h1>
	<p class="muted lead">Your Masters are where you left them. Look in on them, and on your Bestia, from wherever you are.</p>

	<section class="panel rise">
		<button class="btn primary wide" disabled={busy} onclick={() => go('LOGIN')}>Sign in with a passkey</button>
		<button class="btn wide" disabled={busy} onclick={() => go('REGISTER')}>Create an account</button>
		{#if failure}<p class="alert">{failure}</p>{/if}
	</section>

	{#if iosBrowser}
		<p class="muted hint">Tip: add Bestia to your Home Screen (Share, then "Add to Home Screen") to get notifications on this device.</p>
	{/if}
</main>

<style>
	.login {
		display: grid;
		justify-items: center;
		align-content: center;
		min-height: 100dvh;
		text-align: center;
	}

	/* The logo is the page's one ornament: larger than the panel below it, on a glow of its own gold. */
	.logo {
		width: 100%;
		max-width: 32rem;
		padding: 2rem 0 1rem;
		background: radial-gradient(closest-side, color-mix(in srgb, var(--brass) 22%, transparent), transparent);
	}

	.logo img {
		display: block;
		width: 100%;
		height: auto;
		filter: drop-shadow(0 10px 18px rgb(0 0 0 / 55%));
	}

	.lead {
		max-width: 22rem;
		margin: 0 0 1.5rem;
	}

	.panel {
		display: grid;
		gap: 0.6rem;
		width: 100%;
		max-width: 22rem;
	}

	.wide {
		width: 100%;
	}

	.hint {
		max-width: 22rem;
		font-size: 0.85rem;
	}
</style>
