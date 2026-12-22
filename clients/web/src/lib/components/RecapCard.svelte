<script lang="ts">
	import { onMount } from 'svelte';
	import type { LastWorld } from '#lib/api/model.ts';
	import { worldState } from '#lib/world.ts';

	let { masterId }: { masterId: number } = $props();

	let last = $state<LastWorld | null>(null);

	onMount(async () => {
		try {
			last = (await worldState()).last ?? null;
		} catch {
			// The rest of the page does not depend on it.
		}
	});
</script>

{#if last}
	<a class="panel rise tale" href={`/m/${masterId}/recap`}>
		<span class="label">The world before</span>
		<h2>The tales of {last.name}</h2>
		<span class="muted">What they still tell of it, and of you ›</span>
	</a>
{/if}

<style>
	.tale {
		display: grid;
		gap: 0.25rem;
		background:
			radial-gradient(80% 120% at 100% 100%, rgb(194 112 58 / 30%), transparent 70%),
			linear-gradient(180deg, var(--card-hi), var(--card));
	}
</style>
