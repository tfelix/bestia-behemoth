<script lang="ts">
	import { onMount } from 'svelte';
	import type { Fact, WorldRecords } from '#lib/api/model.ts';
	import { worldRecords } from '#lib/gameLog.ts';
	import { guarded } from '#lib/guard.ts';
	import { deed, factLabel, onDay, whenOf } from '#lib/tales.ts';
	import { capitalised } from '#lib/world.ts';

	let world = $state<WorldRecords | null>(null);
	let failure = $state<string | null>(null);
	let filter = $state('');

	async function load() {
		try {
			world = await guarded(worldRecords);
			failure = null;
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	onMount(load);

	/** The heading says already that somebody did the most of it. */
	function line(fact: Fact): string {
		return capitalised(deed(fact.day ? fact : { ...fact, place: 0 }) ?? fact.holders.join(', '));
	}

	/** In the order the world sends them, which puts the numbers before the firsts. */
	const groups = $derived.by(() => {
		const byKind = new Map<string, Fact[]>();
		const wanted = filter.trim().toLowerCase();
		for (const fact of world?.facts ?? []) {
			const label = factLabel(fact.kind);
			if (wanted && !label.toLowerCase().includes(wanted) && !fact.holders.some((h) => h.toLowerCase().includes(wanted))) continue;
			byKind.set(fact.kind, [...(byKind.get(fact.kind) ?? []), fact]);
		}
		return [...byKind].map(([kind, facts]) => ({ kind, label: factLabel(kind), facts }));
	});
</script>

<main class="page wide">
	<header class="top">
		<a href="/gm" class="back">‹ Game master</a>
		<h1>{world ? world.worldName : 'The world'}</h1>
		{#if world}<p class="muted">The numbers as they stand now, {onDay(world.today)}. Players read theirs only once the world has ended.</p>{/if}
		<div class="row">
			<input type="search" placeholder="Filter by number or master" aria-label="Filter by number or master" bind:value={filter} />
			<button class="btn" onclick={load}>Refresh</button>
		</div>
	</header>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if world === null}
		<p class="muted">Counting…</p>
	{:else if groups.length === 0}
		<p class="muted">{filter ? 'Nothing fits.' : 'Nothing has been counted in this world yet.'}</p>
	{:else}
		<div class="columns">
			{#each groups as { kind, label, facts } (kind)}
				<section class="panel rise">
					<h2>{label}</h2>
					<ol class:ranked={facts.length > 1 && facts[1].place > 1}>
						{#each facts as fact, i (i)}
							<li>
								{line(fact)}
								{#if whenOf(fact)}<span class="muted small">{whenOf(fact)}</span>{/if}
							</li>
						{/each}
					</ol>
				</section>
			{/each}
		</div>
	{/if}
</main>

<style>
	.top {
		display: grid;
		gap: 0.4rem;
		margin-bottom: 1rem;
	}

	.top p {
		margin: 0;
	}

	.back {
		font-family: var(--label);
		font-weight: 600;
		color: var(--muted);
	}

	.row {
		display: flex;
		gap: 0.6rem;
	}

	.row input {
		flex: 1;
		max-width: 24rem;
	}

	ol {
		display: grid;
		gap: 0.4rem;
		max-height: 18rem;
		margin: 0.6rem 0 0;
		padding: 0;
		overflow-y: auto;
		list-style: none;
	}

	ol.ranked {
		padding-left: 1.4rem;
		list-style: decimal;
	}

	.small {
		display: block;
		font-size: 0.8rem;
	}
</style>
