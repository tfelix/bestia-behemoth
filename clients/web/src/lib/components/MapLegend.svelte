<script lang="ts">
	import { mapIcon } from '#lib/art.ts';
	import { SERVICE_KINDS, serviceKindName } from '#lib/map/servicesLayer.ts';

	/** The game's legend: every kind of service with its icon, each a switch for whether the map shows it. */
	let { hidden, ontoggle }: { hidden: readonly string[]; ontoggle: (kind: string) => void } = $props();
</script>

<section class="legend panel" aria-label="Legend">
	<h2 class="label">Legend</h2>
	<ul>
		{#each SERVICE_KINDS as kind (kind)}
			{@const shown = !hidden.includes(kind)}
			<li>
				<button class:off={!shown} aria-pressed={shown} title={shown ? 'Hide on the map' : 'Show on the map'} onclick={() => ontoggle(kind)}>
					<img src={mapIcon(`service_${kind.toLowerCase()}`)} alt="" width="24" height="24" />
					{serviceKindName(kind)}
				</button>
			</li>
		{/each}
	</ul>
</section>

<style>
	ul {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
		list-style: none;
		margin: 0.3rem 0 0;
		padding: 0;
	}

	button {
		display: flex;
		align-items: center;
		gap: 0.5rem;
		width: 100%;
		min-height: 2.25rem;
		padding: 0;
		border: 0;
		background: none;
		text-align: left;
		font-size: 0.9rem;
		cursor: pointer;
	}

	img {
		flex: none;
		image-rendering: pixelated;
	}

	.off {
		color: var(--muted);
		text-decoration: line-through;
	}

	.off img {
		opacity: 0.35;
	}
</style>
