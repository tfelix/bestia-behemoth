<script lang="ts">
	import { page } from '$app/state';
	import { getJson } from '#lib/api/client.ts';
	import type { Catalog, CompendiumEntry } from '#lib/api/model.ts';
	import { matches, numberLabel, type Tab } from '#lib/compendium.ts';
	import Detail from '#lib/components/Detail.svelte';
	import Portrait from '#lib/components/Portrait.svelte';
	import { touchesMaster } from '#lib/events.ts';
	import { guarded } from '#lib/guard.ts';
	import { live } from '#lib/live.svelte.ts';
	import { speciesDescription } from '#lib/descriptions.ts';
	import { biomeName, speciesName, weatherName } from '#lib/names.ts';

	type Species = Catalog['bestias'][number];

	const TABS: { tab: Tab; label: string }[] = [
		{ tab: 'all', label: 'All' },
		{ tab: 'seen', label: 'Seen' },
		{ tab: 'caught', label: 'Caught' }
	];

	const masterId = $derived(Number(page.params.id));
	let species = $state<Species[] | null>(null);
	let known = $state(new Map<number, CompendiumEntry>());
	let failure = $state<string | null>(null);
	let query = $state('');
	let tab = $state<Tab>('all');
	let opened = $state<number | null>(null);

	const listed = $derived(
		(species ?? []).filter((s) => {
			const entry = known.get(s.id);
			return matches({ id: s.id, name: entry ? speciesName(s.identifier) : null, caught: !!entry?.caught }, tab, query);
		})
	);
	const shown = $derived((species ?? []).find((s) => s.id === opened) ?? null);
	const caughtCount = $derived([...known.values()].filter((e) => e.caught).length);

	async function load(id: number) {
		try {
			const [catalog, entries] = await guarded(() =>
				Promise.all([getJson<Catalog>('/v1/web-client/catalog'), getJson<CompendiumEntry[]>(`/v1/web-client/masters/${id}/compendium`)])
			);
			species = catalog.bestias.filter((s) => s.inCompendium);
			known = new Map(entries.map((e) => [e.speciesId, e]));
			failure = null;
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	$effect(() => {
		const id = masterId;
		void load(id);
		return live.keepFresh((event) => touchesMaster(event, id), () => load(id));
	});

	/** "Medium · 60 kg", the line the game's compendium shows under the kind. */
	function bodyText(s: Species): string {
		return `${s.size.charAt(0) + s.size.slice(1).toLowerCase()} · ${s.weightKg} kg`;
	}

	function habitatText(s: Species): string {
		return s.habitat.length === 0 ? 'anywhere on land' : s.habitat.map(biomeName).join(', ');
	}

	function comfortText(s: Species): string {
		if (s.comfortMinCelsius == null || s.comfortMaxCelsius == null) return 'Bears the weather like a Bestia Master';
		return `Comfortable from ${s.comfortMinCelsius} °C to ${s.comfortMaxCelsius} °C`;
	}
</script>

<main class="page wide">
	<h1 class="title">Bestia Compendium</h1>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if species === null}
		<p class="muted">Asking the world…</p>
	{:else}
		<div class="filters">
			<input class="search" type="search" placeholder="Search name or number" bind:value={query} />
			<div class="tabs" role="radiogroup" aria-label="Show">
				{#each TABS as t (t.tab)}
					<button class="tab" class:chosen={tab === t.tab} role="radio" aria-checked={tab === t.tab} onclick={() => (tab = t.tab)}
						>{t.label}</button
					>
				{/each}
			</div>
		</div>
		<p class="label">Seen {known.size} · Caught {caughtCount} · {species.length} species</p>

		<div class="split">
			<div class="book">
				{#if listed.length === 0}
					<section class="panel"><p class="muted">No species match.</p></section>
				{/if}
				{#each listed as s (s.id)}
					{@const entry = known.get(s.id)}
					<button
						class="panel entry"
						class:chosen={opened === s.id}
						aria-pressed={opened === s.id}
						onclick={() => (opened = opened === s.id ? null : s.id)}
					>
						<span class="number">{numberLabel(s.id)}</span>
						<span class="picture"><Portrait species={s.identifier} unseen={!entry} /></span>
						<span class="name" class:muted={!entry}>{entry ? speciesName(s.identifier) : '???'}</span>
						{#if entry?.caught}<span class="caught" title="Caught">◆</span>{/if}
					</button>
				{/each}
			</div>

			<Detail open={shown !== null} hint="Pick a species to read about it." label="Species" onclose={() => (opened = null)}>
				{#if shown}
					{@const s = shown}
					{@const entry = known.get(s.id)}
					<div class="detail">
						<div class="large"><Portrait species={s.identifier} unseen={!entry} /></div>
						<div>
							<h2>{entry ? speciesName(s.identifier) : '???'}</h2>
							{#if entry}
								<p class="muted">{s.kind.charAt(0) + s.kind.slice(1).toLowerCase()} · {entry.caught ? 'Caught' : 'Not caught yet'}</p>
								<p class="muted">{bodyText(s)}</p>
								<p><span class="label">Habitat</span><br />{habitatText(s)}</p>
								<p>
									{comfortText(s)}
									{#if s.weather.likes.length > 0}<br />Likes: {s.weather.likes.map(weatherName).join(', ')}{/if}
									{#if s.weather.dislikes.length > 0}<br />Dislikes: {s.weather.dislikes.map(weatherName).join(', ')}{/if}
								</p>
								{#if speciesDescription(s.identifier)}<p>{speciesDescription(s.identifier)}</p>{/if}
								<p class="muted small">First seen {new Date(entry.firstSeen).toLocaleDateString()}</p>
								<a class="btn" href={`/m/${masterId}/map?habitat=${s.id}`}>Show habitat on the map</a>
							{:else}
								<p class="muted">Not seen yet. Bring your Master or one of your Bestia close to one.</p>
							{/if}
						</div>
					</div>
				{/if}
			</Detail>
		</div>
	{/if}
</main>

<style>
	.title {
		margin-bottom: 0.8rem;
	}

	.filters {
		display: grid;
		gap: 0.5rem;
		margin-bottom: 0.4rem;
	}

	.search {
		min-height: 2.5rem;
		padding: 0 0.75rem;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}

	.tabs {
		display: grid;
		grid-template-columns: repeat(3, 1fr);
		gap: 0.35rem;
	}

	.tab {
		min-height: 2.25rem;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
		background: #171310;
		font-family: var(--label);
		font-weight: 600;
		font-size: 0.8rem;
		color: var(--muted);
		cursor: pointer;
	}

	.tab.chosen {
		border-color: var(--brass);
		color: var(--brass);
	}

	.book {
		display: grid;
		gap: 0.6rem;
	}

	.book > .panel {
		margin: 0;
	}

	.entry {
		display: flex;
		align-items: center;
		gap: 0.75rem;
		width: 100%;
		padding: 0.5rem 0.75rem;
		color: inherit;
		font: inherit;
		text-align: left;
		cursor: pointer;
		/* 130 of them: those out of sight cost no layout. */
		content-visibility: auto;
		contain-intrinsic-size: auto 3.7rem;
	}

	.entry.chosen {
		border-color: var(--brass);
	}

	.number {
		min-width: 2.6rem;
		font-family: var(--label);
		font-size: 0.8rem;
		color: var(--muted);
	}

	.name {
		flex: 1;
		font-family: var(--display);
		font-weight: 600;
	}

	.caught {
		color: var(--brass);
	}

	.picture {
		flex: none;
		width: 2.6rem;
	}

	.large {
		width: 9rem;
		margin: 0 auto 0.6rem;
	}

	.detail p {
		margin: 0.4rem 0;
	}

	.small {
		font-size: 0.85rem;
	}

	@media (min-width: 48rem) {
		.filters {
			grid-template-columns: minmax(0, 1fr) 20rem;
		}

		.book {
			grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
		}

		.entry {
			position: relative;
			flex-direction: column;
			gap: 0.35rem;
			padding: 0.75rem;
			text-align: center;
			contain-intrinsic-size: auto 13rem;
		}

		.picture {
			order: -1;
			width: 100%;
		}

		.caught {
			position: absolute;
			top: 0.9rem;
			right: 1.1rem;
			text-shadow: 0 0 3px #000, 0 0 3px #000;
		}
	}

	@media (min-width: 64rem) {
		.large {
			width: 100%;
		}
	}
</style>
