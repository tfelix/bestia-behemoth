<script lang="ts">
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { finishLogin } from '#lib/auth.ts';
	import { landingPath } from '#lib/lastMaster.ts';

	let failure = $state<string | null>(null);

	onMount(async () => {
		try {
			const returnTo = await finishLogin(page.url);
			await goto(returnTo ?? (await landingPath()), { replaceState: true });
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	});
</script>

<main class="page">
	{#if failure}
		<p class="alert">{failure}</p>
		<a class="btn" href="/login">Back to sign-in</a>
	{:else}
		<p class="muted">Signing you in…</p>
	{/if}
</main>
