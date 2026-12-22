<script lang="ts">
	import { mapIcon } from '#lib/art.ts';
	import { SERVICE_KINDS, serviceKindName } from '#lib/map/services.ts';
	import { SITE_GROUPS, siteKindName } from '#lib/map/sites.ts';

	/**
	 * What the symbols on the map mean. A kind of service and a group of sites is a switch for whether the map shows
	 * it; [hidden] holds the keys of those switched off, the same list as in the game.
	 */
	let { hidden, ontoggle }: { hidden: readonly string[]; ontoggle: (key: string) => void } = $props();

	const TIERS = ['City', 'Town', 'Village', 'Hamlet'];
</script>

<section class="legend panel" aria-label="Legend">
	<h2 class="label">Services</h2>
	<ul>
		{#each SERVICE_KINDS as kind (kind)}
			{@const shown = !hidden.includes(kind)}
			<li>
				<button class:off={!shown} aria-pressed={shown} title={shown ? 'Hide on the map' : 'Show on the map'} onclick={() => ontoggle(kind)}>
					<img class="pixels" src={mapIcon(`service_${kind.toLowerCase()}`)} alt="" width="24" height="24" />
					{serviceKindName(kind)}
				</button>
			</li>
		{/each}
	</ul>

	<h2 class="label">Settlements</h2>
	<ul>
		{#each TIERS as tier (tier)}
			<li class="kind"><span class="stamp"><img src={mapIcon(`tier_${tier.toLowerCase()}`)} alt="" width="26" height="26" /></span>{tier}</li>
		{/each}
	</ul>

	<h2 class="label">Sites</h2>
	{#each SITE_GROUPS as group (group.key)}
		{@const shown = !hidden.includes(group.key)}
		<div class="group" class:off={!shown}>
			<button class="switch" aria-pressed={shown} title={shown ? 'Hide on the map' : 'Show on the map'} onclick={() => ontoggle(group.key)}>
				{group.name}
				<span class="state">{shown ? 'shown' : 'hidden'}</span>
			</button>
			<ul>
				{#each group.kinds as kind (kind)}
					<li class="kind"><span class="stamp"><img src={mapIcon(`site_${kind.toLowerCase()}`)} alt="" width="26" height="26" /></span>{siteKindName({ kind })}</li>
				{/each}
			</ul>
		</div>
	{/each}
</section>

<style>
	h2:not(:first-child) {
		margin-top: 0.9rem;
	}

	ul {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(7.5rem, 1fr));
		gap: 0 0.5rem;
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
		font-size: 0.85rem;
		line-height: 1.2;
		cursor: pointer;
	}

	.group ul {
		margin-top: 0;
	}

	/* Rows for a finger, closer together where there is a mouse. */
	@media (pointer: fine) {
		button {
			min-height: 1.9rem;
		}

		.kind {
			min-height: 1.75rem;
		}
	}

	.switch {
		justify-content: space-between;
		font-weight: 600;
	}

	.state {
		font: 600 0.72rem var(--label);
		color: var(--brass);
	}

	.kind {
		display: flex;
		align-items: center;
		gap: 0.5rem;
		min-height: 1.9rem;
		font-size: 0.8rem;
		line-height: 1.2;
	}

	/* The symbols are ink for the map's ground, too dark for the panel's leather. */
	.stamp {
		display: grid;
		flex: none;
		place-items: center;
		width: 1.5rem;
		height: 1.5rem;
		border-radius: 0.25rem;
		background: #cdbf95;
	}

	img {
		flex: none;
	}

	.pixels {
		image-rendering: pixelated;
	}

	.off {
		color: var(--muted);
	}

	button.off {
		text-decoration: line-through;
	}

	.off img {
		opacity: 0.35;
	}

	.off .state {
		color: var(--muted);
	}
</style>
