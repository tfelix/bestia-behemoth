<script lang="ts">
	import type { Snippet } from 'svelte';

	/** What is picked in a list: a sheet over the tabs on a phone, a pane beside the list on a desktop. */
	let { open, hint, label, onclose, children }: { open: boolean; hint: string; label: string; onclose: () => void; children: Snippet } = $props();
</script>

<svelte:window onkeydown={(e) => e.key === 'Escape' && open && onclose()} />

<aside class="detail panel" class:open aria-label={label}>
	{#if open}
		<button class="close" onclick={onclose} aria-label="Close">✕</button>
		{@render children()}
	{:else}
		<p class="muted">{hint}</p>
	{/if}
</aside>

<style>
	.detail {
		position: fixed;
		inset: auto 0 calc(var(--nav-height) + env(safe-area-inset-bottom)) var(--rail-width);
		z-index: 900;
		max-height: 55dvh;
		margin: 0;
		overflow-y: auto;
		border-radius: var(--radius) var(--radius) 0 0;
		box-shadow: 0 -10px 24px rgb(0 0 0 / 60%);
	}

	.detail:not(.open) {
		display: none;
	}

	.close {
		float: right;
		min-width: 2.5rem;
		min-height: 2.5rem;
		margin: -0.5rem -0.5rem 0 0.5rem;
		border: 0;
		background: none;
		color: var(--muted);
		cursor: pointer;
	}

	@media (max-width: 63.99rem) {
		/* So the last rows can be scrolled out from under the sheet. */
		:global(.page:has(.detail.open)) {
			padding-bottom: calc(var(--nav-height) + 58dvh);
		}
	}

	@media (min-width: 64rem) {
		.detail,
		.detail:not(.open) {
			position: sticky;
			inset: var(--gutter) auto auto auto;
			z-index: 1;
			display: block;
			max-height: calc(100dvh - 2 * var(--gutter));
			border-radius: var(--radius);
			box-shadow: 0 6px 18px rgb(0 0 0 / 35%);
		}
	}
</style>
