<script lang="ts">
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { refresh } from '#lib/auth.ts';
	import { landingPath } from '#lib/lastMaster.ts';

	let failure = $state<string | null>(null);

	// A start from the home screen: resume the session if the refresh cookie still holds one, on the last Master.
	async function resume() {
		failure = null;
		try {
			await goto((await refresh()) ? await landingPath() : '/login', { replaceState: true });
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	onMount(() => void resume());
</script>

<main class="page">
	{#if failure}
		<p class="alert">{failure}</p>
		<button class="btn" onclick={resume}>Try again</button>
	{:else}
		<p class="muted">Opening the ledger…</p>
	{/if}
</main>
