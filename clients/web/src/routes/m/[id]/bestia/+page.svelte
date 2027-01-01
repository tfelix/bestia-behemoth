<script lang="ts">
	import { tick } from 'svelte';
	import { page } from '$app/state';
	import { ApiError, getJson, sendJson, sendOnce } from '#lib/api/client.ts';
	import {
		COURAGE,
		JOBS,
		type AreaWrite,
		type Bestia,
		type BestiaOrders,
		type BestiaPlace,
		type BestiaPlaces,
		type Catalog,
		type ChestWrite,
		type OrderPreset,
		type PresetWrite
	} from '#lib/api/model.ts';
	import Age from '#lib/components/Age.svelte';
	import Portrait from '#lib/components/Portrait.svelte';
	import { touchesMaster } from '#lib/events.ts';
	import { guarded } from '#lib/guard.ts';
	import { live } from '#lib/live.svelte.ts';
	import { COURAGE_NAME, JOB_TEXT, itemName, speciesName } from '#lib/names.ts';
	import {
		ACTION_NAME,
		CARE_LISTS,
		CONDITIONS,
		GATHERED_ITEMS,
		GATHER_CATEGORIES,
		LEAVE_WHEN,
		MAX_ITEMS,
		MAX_KEEP,
		MAX_RULES,
		NUMBERS,
		GUILD_STORAGE,
		carries,
		changed,
		draftOf,
		fallbacksFor,
		gathers,
		hasGivableChanges,
		mayTake,
		newRule,
		ordersOf,
		routeEndOf,
		ruleOf,
		sheetOf,
		withRouteEnd,
		withItem,
		withSkip,
		type OrderDraft
	} from '#lib/orders.ts';
	import { activityText } from '#lib/activity.ts';
	import { stopJourney, travelStatus } from '#lib/travel.ts';
	import { wide } from '#lib/wide.ts';

	type Draft = OrderDraft & { sending: boolean; note: string | null; presetName: string };

	const masterId = $derived(Number(page.params.id));
	let bestias = $state<Bestia[] | null>(null);
	let presets = $state<OrderPreset[]>([]);
	let places = $state<BestiaPlaces>({ places: [], chests: [] });
	let chestToName = $state<number | null>(null);
	let chestName = $state('');
	let drafts = $state<Record<number, Draft>>({});
	/** The one whose orders a desktop shows beside the roster; a phone shows them all, one below the other. */
	let picked = $state(Number(page.url.searchParams.get('bestia')) || 0);
	const shown = $derived(wide.current ? (bestias ?? []).filter((b, _, all) => b.id === (all.find((it) => it.id === picked) ?? all[0]).id) : (bestias ?? []));
	let failure = $state<string | null>(null);
	let items = $state<Catalog['items']>([]);

	type Item = Catalog['items'][number];

	function byName(a: Item, b: Item): number {
		return itemName(a.identifier).localeCompare(itemName(b.identifier));
	}

	/** What a bestia could use on itself: the usable items. */
	const usableItems = $derived(items.filter((item) => item.type === 'USABLE').sort(byName));
	const gatheredItems = $derived(items.filter((item) => GATHERED_ITEMS.includes(item.id)).sort(byName));
	const allItems = $derived([...items].sort(byName));

	function nameOfItem(itemId: number): string {
		const item = items.find((each) => each.id === itemId);
		return item ? itemName(item.identifier) : `#${itemId}`;
	}

	function freshDraft(b: Bestia, note: string | null = null, presetName: string = ''): Draft {
		return { ...draftOf(b), sending: false, note, presetName };
	}

	/** The draft for [b], read again after [before]: a new one, unless the player has changes in it. */
	function draftAfterReload(b: Bestia, before: Bestia | undefined): Draft {
		const draft = drafts[b.id];
		if (!draft || !before) return freshDraft(b);
		if (draft.sending) return draft;
		if (!hasGivableChanges(before, draft, presets, places.places)) return freshDraft(b, draft.note, draft.presetName);
		if (changed(b, draftOf(before))) draft.note = 'Its orders were changed meanwhile. Giving these replaces them.';
		return draft;
	}

	async function load(id: number) {
		try {
			const [roster, ...rest] = await guarded(() =>
				Promise.all([
					getJson<Bestia[]>(`/v1/web-client/masters/${id}/bestias`),
					getJson<OrderPreset[]>(`/v1/web-client/masters/${id}/order-presets`),
					getJson<BestiaPlaces>(`/v1/web-client/masters/${id}/places`)
				])
			);
			const before = bestias ?? [];
			[presets, places] = rest;
			for (const b of roster) drafts[b.id] = draftAfterReload(b, before.find((it) => it.id === b.id));
			bestias = roster;
			failure = null;
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	$effect(() => {
		void getJson<Catalog>('/v1/web-client/catalog')
			.then((catalog) => (items = catalog.items))
			.catch(() => {});
	});

	$effect(() => {
		const id = masterId;
		void load(id);
		return live.keepFresh((event) => touchesMaster(event, id), () => load(id));
	});

	// A link to one Bestia: a phone has them all on one page, so it goes there once they are loaded.
	let arrived = false;
	$effect(() => {
		if (arrived || bestias === null || wide.current) return;
		arrived = true;
		void tick().then(() => document.getElementById(`bestia-${picked}`)?.scrollIntoView());
	});

	let stopping = $state<number | null>(null);

	async function stop(b: Bestia) {
		stopping = b.id;
		try {
			await guarded(() => stopJourney(masterId, b.id, crypto.randomUUID()));
			await load(masterId);
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		} finally {
			stopping = null;
		}
	}

	function presetOf(id: number | null): OrderPreset | undefined {
		return presets.find((preset) => preset.id === id);
	}

	/** Following a preset takes its job and courage; its own numbers start empty. */
	function follow(draft: Draft, presetId: number | null) {
		draft.presetId = presetId;
		const preset = presetOf(presetId);
		if (!preset) return;
		draft.job = preset.sheet.job;
		draft.courage = preset.sheet.courage;
		draft.numbers = {};
	}

	function noteOf(e: unknown): string {
		return e instanceof ApiError && e.status === 504 ? 'No answer yet - send again to make sure.' : String((e as Error).message);
	}

	async function give(b: Bestia) {
		const draft = drafts[b.id];
		draft.sending = true;
		draft.note = null;
		try {
			const stored = await guarded(() =>
				sendOnce<BestiaOrders>('PUT', `/v1/web-client/masters/${masterId}/bestias/${b.id}/orders`, ordersOf(draft))
			);
			Object.assign(b, stored);
			drafts[b.id] = freshDraft(b, 'Orders given.');
		} catch (e) {
			draft.sending = false;
			draft.note = noteOf(e);
		}
	}

	/** Under a name already in use, it changes that preset, and so every Bestia that follows it. */
	async function saveAsPreset(draft: Draft) {
		const write: PresetWrite = { name: draft.presetName.trim(), sheet: sheetOf(draft) };
		const existing = presets.find((preset) => preset.name === write.name);
		const [method, path] = existing
			? ['PUT', `/v1/web-client/masters/${masterId}/order-presets/${existing.id}`]
			: ['POST', `/v1/web-client/masters/${masterId}/order-presets`];
		try {
			presets = await guarded(() => sendJson<OrderPreset[]>(method, path, write, { 'Idempotency-Key': crypto.randomUUID() }));
			draft.note = `Saved as "${write.name}".`;
			draft.presetName = '';
			if (existing) await load(masterId);
		} catch (e) {
			draft.note = noteOf(e);
		}
	}

	const areas = $derived(places.places.filter((place) => place.kind === 'AREA'));
	const namedChests = $derived(places.places.filter((place) => place.kind === 'CHEST'));
	const unnamedChests = $derived(places.chests.filter((chest) => !namedChests.some((place) => place.chestStructureId === chest.structureId)));

	async function placeWrite(method: string, suffix: string, body: unknown) {
		try {
			places = await guarded(() =>
				sendJson<BestiaPlaces>(method, `/v1/web-client/masters/${masterId}/places${suffix}`, body, {
					'Idempotency-Key': crypto.randomUUID()
				})
			);
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	function resizeArea(area: BestiaPlace, radius: number) {
		const write: AreaWrite = { name: area.name, eastMetres: area.eastMetres, northMetres: area.northMetres, radius };
		void placeWrite('PUT', `/areas/${area.id}`, write);
	}

	function nameChest() {
		if (chestToName == null || !chestName.trim()) return;
		const write: ChestWrite = { name: chestName.trim(), chestStructureId: chestToName };
		void placeWrite('POST', '/chests', write);
		chestName = '';
		chestToName = null;
	}

	/** Deleting a place sends the Bestias that worked there back to their home and nearest chest. */
	async function deletePlace(place: BestiaPlace) {
		await placeWrite('DELETE', `/${place.id}`, undefined);
		await load(masterId);
	}

	async function deletePreset(preset: OrderPreset) {
		try {
			await guarded(() =>
				sendJson<OrderPreset[]>('DELETE', `/v1/web-client/masters/${masterId}/order-presets/${preset.id}`, undefined, {
					'Idempotency-Key': crypto.randomUUID()
				})
			);
			await load(masterId);
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}
</script>

{#snippet itemList(name: string, chosen: number[], choices: Item[], set: (next: number[]) => void)}
	<div class="items">
		<span class="muted small">{name}</span>
		{#each chosen as itemId (itemId)}
			<span class="item"
				>{nameOfItem(itemId)}
				<button class="btn small" aria-label="Remove item" onclick={() => set(chosen.filter((id) => id !== itemId))}>×</button></span
			>
		{/each}
		{#if chosen.length < MAX_ITEMS}
			<select
				aria-label={`${name}: add an item`}
				value=""
				onchange={(e) => {
					set(withItem(chosen, Number(e.currentTarget.value)));
					e.currentTarget.value = '';
				}}
			>
				<option value="">Add…</option>
				{#each choices as item (item.id)}<option value={item.id}>{itemName(item.identifier)}</option>{/each}
			</select>
		{/if}
	</div>
{/snippet}

<main class="page wide">
	<div class="top">
		<h1 class="title">Bestia</h1>
		<span class="links">
			<a class="btn in-rail" href={`/m/${masterId}/diary`}>Diary</a>
			<a class="btn in-rail" href={`/m/${masterId}/workshop`}>Workshop</a>
		</span>
	</div>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if bestias === null}
		<p class="muted">Asking the world…</p>
	{:else if bestias.length === 0}
		<section class="panel"><p class="muted">This Master has no Bestia yet.</p></section>
	{:else}
		<div class="desk">
			{#if wide.current}
				<nav class="panel roster" aria-label="Your Bestia">
					{#each bestias as b (b.id)}
						<button class:chosen={shown[0]?.id === b.id} aria-pressed={shown[0]?.id === b.id} onclick={() => (picked = b.id)}>
							<Portrait species={b.species} size="3rem" />
							<span>
								<strong>{b.name ?? speciesName(b.species)}</strong>
								<span class="muted small">{b.activity && !b.journey ? activityText(b.activity) : travelStatus(b)}</span>
							</span>
						</button>
					{/each}
				</nav>
			{/if}
			<div>
				{#each shown as b (b.id)}
					{@const draft = drafts[b.id]}
					<section class="panel rise" id={`bestia-${b.id}`}>
						<div class="head">
							<Portrait species={b.species} size="4rem" />
							<div class="who">
								<h2>{b.name ?? speciesName(b.species)}</h2>
								<span class="muted">{speciesName(b.species)} · Level {b.level}</span>
							</div>
							<Age asOf={b.asOf} live={b.inWorld} />
						</div>

						<p class="travel">
							<span class="muted small">{b.activity && !b.journey ? activityText(b.activity) : travelStatus(b)}</span>
							{#if b.journey}
								<button class="btn" disabled={stopping === b.id} onclick={() => stop(b)}>Stop</button>
							{:else if b.inWorld}
								<a class="btn" href={`/m/${masterId}/map`}>Send…</a>
							{/if}
						</p>

						{#if draft}
							{@const following = presetOf(draft.presetId)}
							<label class="field">
								<span class="label">Orders</span>
								<select value={draft.presetId ?? ''} onchange={(e) => follow(draft, e.currentTarget.value ? Number(e.currentTarget.value) : null)}>
									<option value="">Its own</option>
									{#each presets as preset (preset.id)}<option value={preset.id}>Preset: {preset.name}</option>{/each}
								</select>
							</label>

							<div class="label">Job</div>
							<div class="jobs" role="radiogroup" aria-label="Job">
								{#each JOBS as job (job)}
									<button
										class="job"
										class:chosen={draft.job === job}
										role="radio"
										aria-checked={draft.job === job}
										disabled={!!following || !mayTake(b.allowedJobs, job)}
										title={mayTake(b.allowedJobs, job) ? undefined : 'This species cannot do this job.'}
										onclick={() => (draft.job = job)}>{JOB_TEXT[job].name}</button
									>
								{/each}
							</div>
							<p class="muted small">{JOB_TEXT[draft.job]?.text}</p>

							<label class="courage">
								<span class="label">Courage <strong>{COURAGE_NAME[draft.courage] ?? draft.courage}</strong></span>
								<input
									type="range"
									min="0"
									max={COURAGE.length - 1}
									step="1"
									disabled={!!following}
									value={COURAGE.indexOf(draft.courage as (typeof COURAGE)[number])}
									oninput={(e) => (draft.courage = COURAGE[Number(e.currentTarget.value)])}
								/>
								<span class="ends muted small"><span>Careful</span><span>Brave</span></span>
							</label>
							<label title="It does not help you or your other Bestias in a fight. For a frail Bestia that should keep away.">
								<input type="checkbox" bind:checked={draft.staysOutOfFights} />
								Stays out of others' fights
							</label>
							{#if !following && carries(draft)}
								<div class="label">Route <span class="muted small">(two of your named chests)</span></div>
								<label class="field">
									<span class="label">From</span>
									<select bind:value={draft.route.fromPlaceId}>
										<option value={undefined}>Choose a chest…</option>
										{#each namedChests as chest (chest.id)}<option value={chest.id}>{chest.name}</option>{/each}
									</select>
								</label>
								<label class="field">
									<span class="label">To</span>
									<select value={routeEndOf(draft.route)} onchange={(e) => (draft.route = withRouteEnd(draft.route, e.currentTarget.value))}>
										<option value="">Choose a chest…</option>
										{#each namedChests as chest (chest.id)}<option value={String(chest.id)}>{chest.name}</option>{/each}
										<option value={GUILD_STORAGE}>Your guild's storage (deposit only)</option>
									</select>
								</label>
								{@render itemList('Carry only (none: all but food)', draft.route.carry, allItems, (next) => (draft.route.carry = next))}
								{#if !draft.route.toGuildStorage}
								<div class="rule">
									<span class="muted small">Bring back enough</span>
									<select bind:value={draft.route.keepItemId}>
										<option value={undefined}>nothing</option>
										{#each usableItems as item (item.id)}<option value={item.id}>{itemName(item.identifier)}</option>{/each}
									</select>
									{#if draft.route.keepItemId != null}
										<span class="muted small">to keep</span>
										<input type="number" min="1" max={MAX_KEEP} bind:value={draft.route.keepAmount} />
										<span class="muted small">at From</span>
									{/if}
								</div>
								{/if}
								<label class="field">
									<span class="label">Leaves when</span>
									<select bind:value={draft.route.leaveWhen}>
										{#each LEAVE_WHEN as leave (leave.key)}<option value={leave.key}>{leave.name}</option>{/each}
									</select>
								</label>
							{/if}
							{#if following}
								<p class="muted small">Job, courage, fallback and rules come from the preset. Numbers set below stay this Bestia's own.</p>
							{/if}

							<details class="tune">
								<summary>Fine-tune</summary>

								{#if !following && fallbacksFor(draft.job).length > 0}
									<label class="field">
										<span class="label">When there is nothing to do</span>
										<select bind:value={draft.fallbackJob}>
											<option value={null}>Rest</option>
											{#each fallbacksFor(draft.job) as job (job)}<option value={job} disabled={!mayTake(b.allowedJobs, job)}>{JOB_TEXT[job].name}</option>{/each}
										</select>
									</label>
								{/if}

								{#if !following}
									<label class="field">
										<span class="label">Works in</span>
										<select bind:value={draft.areaPlaceId}>
											<option value={null}>The area around its home</option>
											{#each areas as area (area.id)}<option value={area.id}>{area.name}</option>{/each}
										</select>
									</label>
									<label class="field">
										<span class="label">Brings its goods to</span>
										<select bind:value={draft.chestPlaceId}>
											<option value={null}>The nearest chest</option>
											{#each namedChests as chest (chest.id)}<option value={chest.id}>{chest.name}</option>{/each}
										</select>
									</label>
								{/if}

								<div class="label">Numbers <span class="muted small">(empty: chosen by courage and job)</span></div>
								<div class="numbers">
									{#each NUMBERS as number (number.key)}
										<label class="number">
											<span>{number.name}</span>
											<input
												type="number"
												min={number.min}
												max={number.max}
												placeholder="auto"
												bind:value={draft.numbers[number.key]}
											/>
											<span class="muted small">{number.unit}</span>
										</label>
									{/each}
								</div>

								{#if !following}
									{#if gathers(draft)}
										<div class="label">Gathers</div>
										<div class="items">
											{#each GATHER_CATEGORIES as category (category.key)}
												<label title={category.text}>
													<input
														type="checkbox"
														checked={!draft.gatherFilter.skip.includes(category.key)}
														onchange={(e) => (draft.gatherFilter.skip = withSkip(draft.gatherFilter.skip, category.key, !e.currentTarget.checked))}
													/>
													{category.name}
												</label>
											{/each}
										</div>
										{@render itemList('Only these items (none: all)', draft.gatherFilter.onlyItems, gatheredItems, (next) => (draft.gatherFilter.onlyItems = next))}
									{/if}

									<div class="label">Care items <span class="muted small">(it also uses common food and bandages)</span></div>
									{#each CARE_LISTS as list (list.key)}
										{@render itemList(list.name, draft.careItems[list.key], usableItems, (next) => (draft.careItems[list.key] = next))}
									{/each}

									<div class="label">Rules <span class="muted small">(read from the top, the first that holds decides)</span></div>
									{#each draft.rules as rule, i (i)}
										{@const condition = CONDITIONS[rule.condition]}
										<div class="rule">
											<span class="muted small">When</span>
											<select bind:value={rule.condition} onchange={() => (draft.rules[i] = ruleOf(rule))}>
												{#each Object.entries(CONDITIONS) as [key, c] (key)}<option value={key}>{c.name}</option>{/each}
											</select>
											{#if condition.takesThreshold}
												<input class="threshold" type="number" min="1" max="99" bind:value={rule.threshold} /><span>%</span>
											{/if}
											<span class="muted small">then</span>
											<select bind:value={rule.action}>
												{#each condition.actions as action (action)}<option value={action}>{ACTION_NAME[action]}</option>{/each}
											</select>
											<button class="btn small" aria-label="Remove rule" onclick={() => draft.rules.splice(i, 1)}>×</button>
										</div>
									{/each}
									{#if draft.rules.length < MAX_RULES}
										<button class="btn small" onclick={() => draft.rules.push(newRule())}>Add rule</button>
									{/if}

									<div class="save-preset">
										<input placeholder="Preset name" maxlength="32" bind:value={draft.presetName} />
										<button class="btn small" disabled={!draft.presetName.trim()} onclick={() => saveAsPreset(draft)}>
											Save as preset
										</button>
									</div>
								{/if}
							</details>

							<div class="actions">
								<button class="btn primary" disabled={!changed(b, draft) || draft.sending} onclick={() => give(b)}>
									{draft.sending ? 'Sending…' : 'Give the order'}
								</button>
								{#if draft.note}<span class="muted small">{draft.note}</span>{/if}
							</div>
						{/if}
					</section>
				{/each}

				<section class="panel rise">
					<h2>Places</h2>
					<p class="muted small">Work areas are made on the map: tap the ground, then "Make a work area here". Many Bestias can share one.</p>
					{#each areas as area (area.id)}
						<div class="preset">
							<span>{area.name}</span>
							<label class="muted small"
								>radius <input
									class="threshold"
									type="number"
									min="4"
									max="64"
									value={area.radius}
									onchange={(e) => resizeArea(area, Number(e.currentTarget.value))}
								/> tiles</label
							>
							<button class="btn small" onclick={() => deletePlace(area)}>Delete</button>
						</div>
					{/each}
					{#each namedChests as chest (chest.id)}
						<div class="preset">
							<span>{chest.name}</span>
							<span class="muted small">a chest</span>
							<button class="btn small" onclick={() => deletePlace(chest)}>Delete</button>
						</div>
					{/each}
					{#if unnamedChests.length > 0}
						<div class="save-preset">
							<select bind:value={chestToName} aria-label="Chest to name">
								<option value={null}>Name a chest…</option>
								{#each unnamedChests as chest (chest.structureId)}
									<option value={chest.structureId}>Chest at {Math.round(chest.eastMetres)} E, {Math.round(chest.northMetres)} N</option>
								{/each}
							</select>
							<input placeholder="Name" maxlength="32" bind:value={chestName} />
							<button class="btn small" disabled={chestToName == null || !chestName.trim()} onclick={nameChest}>Name it</button>
						</div>
					{/if}
				</section>

				{#if presets.length > 0}
					<section class="panel rise">
						<h2>Presets</h2>
						<p class="muted small">Change a preset by saving a Bestia's orders under its name again. Deleting one leaves its Bestias their orders.</p>
						{#each presets as preset (preset.id)}
							<div class="preset">
								<span>{preset.name}</span>
								<span class="muted small">{JOB_TEXT[preset.sheet.job]?.name}, {COURAGE_NAME[preset.sheet.courage]} · {preset.bestias} following</span>
								<button class="btn small" onclick={() => deletePreset(preset)}>Delete</button>
							</div>
						{/each}
					</section>
				{/if}
			</div>
		</div>
	{/if}
</main>

<style>
	.title {
		margin-bottom: 0.8rem;
	}

	.top {
		display: flex;
		justify-content: space-between;
		align-items: baseline;
	}

	.links {
		display: flex;
		gap: 0.4rem;
	}

	.head {
		display: flex;
		justify-content: space-between;
		align-items: flex-start;
		gap: 0.75rem;
		margin-bottom: 0.8rem;
	}

	.who {
		flex: 1;
	}

	.travel {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: 0.5rem;
		margin: 0 0 0.8rem;
	}

	.jobs {
		display: grid;
		grid-template-columns: repeat(2, 1fr);
		gap: 0.35rem;
		margin-top: 0.35rem;
	}

	.job {
		min-height: 2.5rem;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
		background: #171310;
		font-family: var(--label);
		font-weight: 600;
		font-size: 0.8rem;
		color: var(--muted);
		cursor: pointer;
	}

	.job.chosen {
		border-color: var(--brass);
		background: linear-gradient(180deg, #3a2f22, #241d16);
		color: var(--brass);
		box-shadow: inset 0 0 0 1px rgb(201 164 92 / 30%);
	}

	.small {
		font-size: 0.85rem;
	}

	.courage {
		display: grid;
		gap: 0.3rem;
		margin: 0.6rem 0 0.9rem;
	}

	.courage input {
		accent-color: var(--accent);
	}

	.ends {
		display: flex;
		justify-content: space-between;
	}

	.actions {
		display: flex;
		align-items: center;
		gap: 0.8rem;
	}

	/* As the chat line: a dark field in the panel's own edge. */
	select,
	input:not([type='range']) {
		min-height: 2.25rem;
		padding: 0 0.6rem;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}

	.field {
		display: grid;
		gap: 0.3rem;
		margin-bottom: 0.7rem;
	}

	.tune {
		margin: 0 0 0.9rem;
	}

	.tune summary {
		cursor: pointer;
		font-family: var(--label);
		color: var(--brass);
		margin-bottom: 0.6rem;
	}

	.numbers {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(9rem, 1fr));
		gap: 0.5rem;
		margin: 0.35rem 0 0.8rem;
	}

	.number {
		display: grid;
		gap: 0.2rem;
	}

	.rule,
	.save-preset,
	.preset {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.4rem;
		margin: 0.35rem 0;
	}

	.threshold {
		width: 4rem;
	}

	.items {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.4rem;
		margin: 0.35rem 0 0.6rem;
	}

	.item {
		display: inline-flex;
		align-items: center;
		gap: 0.3rem;
		padding-left: 0.5rem;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
	}

	.preset span:first-child {
		font-weight: 600;
	}

	@media (min-width: 48rem) {
		.jobs {
			grid-template-columns: repeat(auto-fill, minmax(8rem, 1fr));
		}
	}

	@media (min-width: 64rem) {
		.desk {
			display: grid;
			grid-template-columns: 20rem minmax(0, 1fr);
			gap: 0.85rem;
			align-items: start;
			margin-top: 0.8rem;
		}

		.roster {
			position: sticky;
			top: var(--gutter);
			display: grid;
			gap: 0.25rem;
			max-height: calc(100dvh - 2 * var(--gutter));
			overflow-y: auto;
		}

		.roster button {
			display: flex;
			align-items: center;
			gap: 0.75rem;
			padding: 0.45rem;
			border: 1px solid transparent;
			border-radius: 0.45rem;
			background: none;
			text-align: left;
			cursor: pointer;
		}

		.roster button.chosen {
			border-color: var(--brass);
			background: #171310;
		}

		.roster button > span:last-child {
			display: grid;
		}
	}
</style>
