<script lang="ts">
	import { page } from '$app/state';
	import { DEVICE_PAUSE_TEXT, PAUSE_TEXT, stationName } from '#lib/activity.ts';
	import { ApiError, getJson, sendJson } from '#lib/api/client.ts';
	import type { Bestia, DeviceProgress, QueueOrder, StationView, WorkerOrder, Workshop } from '#lib/api/model.ts';
	import { touchesMaster } from '#lib/events.ts';
	import ItemIcon from '#lib/components/ItemIcon.svelte';
	import { guarded } from '#lib/guard.ts';
	import { live } from '#lib/live.svelte.ts';
	import { itemName, speciesName } from '#lib/names.ts';

	/** A recipe picked to queue at a station, and how many. */
	type Pick = { recipeId: number | null; amount: number };

	const masterId = $derived(Number(page.params.id));
	const path = $derived(`/v1/web-client/masters/${masterId}/workshop`);
	let workshop = $state<Workshop | null>(null);
	let bestias = $state<Bestia[]>([]);
	let picks = $state<Record<number, Pick>>({});
	let failure = $state<string | null>(null);
	let note = $state<Record<number, string>>({});
	let busy = $state<number | null>(null);
	/** Ticks once a second, so a device's time left counts down between two answers. */
	let now = $state(Date.now());

	$effect(() => {
		const timer = setInterval(() => (now = Date.now()), 1000);
		return () => clearInterval(timer);
	});

	async function load(id: number) {
		try {
			[workshop, bestias] = await guarded(() =>
				Promise.all([
					getJson<Workshop>(`/v1/web-client/masters/${id}/workshop`),
					getJson<Bestia[]>(`/v1/web-client/masters/${id}/bestias`)
				])
			);
			for (const station of workshop.stations) picks[station.id] ??= { recipeId: null, amount: 1 };
			failure = null;
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	$effect(() => {
		const id = masterId;
		void load(id);
		return live.on((event) => touchesMaster(event, id) && void load(id));
	});

	/** Every write answers with the whole workshop. */
	async function write(station: StationView, method: string, suffix: string, body: unknown) {
		busy = station.id;
		note[station.id] = '';
		try {
			workshop = await guarded(() =>
				sendJson<Workshop>(method, `${path}/${station.id}${suffix}`, body, { 'Idempotency-Key': crypto.randomUUID() })
			);
		} catch (e) {
			note[station.id] = e instanceof ApiError && e.status === 400 ? 'The station refused that.' : String((e as Error).message);
		} finally {
			busy = null;
		}
	}

	function queue(station: StationView) {
		const pick = picks[station.id];
		if (pick.recipeId == null) return;
		const order: QueueOrder = { recipeId: pick.recipeId, amount: pick.amount };
		void write(station, 'POST', '/queue', order);
	}

	function workerValue(station: StationView): string {
		if (station.worker === 'BESTIA') return String(station.workerBestiaId);
		return station.worker === 'ANY_FREE_CRAFTER' ? 'any' : 'owner';
	}

	function setWorker(station: StationView, value: string) {
		const order: WorkerOrder =
			value === 'any' ? { anyFreeCrafter: true } : value === 'owner' ? { anyFreeCrafter: false } : { playerBestiaId: Number(value), anyFreeCrafter: false };
		void write(station, 'PUT', '/worker', order);
	}

	function bestiaName(b: Bestia): string {
		return b.name ?? speciesName(b.species);
	}

	/** How far the device has got with what it works on now, 0 to 100. */
	function progress(device: DeviceProgress): number {
		if (device.jobStartedAtEpochMs == null || device.jobReadyAtEpochMs == null) return 0;
		const total = Math.max(device.jobReadyAtEpochMs - device.jobStartedAtEpochMs, 1);
		return Math.min(100, Math.max(0, ((now - device.jobStartedAtEpochMs) / total) * 100));
	}

	/** Time left on what the device works on, as 3 h 05 min or 4 min 12 s. */
	function timeLeft(device: DeviceProgress): string {
		const seconds = Math.max(0, Math.round(((device.jobReadyAtEpochMs ?? now) - now) / 1000));
		if (seconds >= 3600) return `${Math.floor(seconds / 3600)} h ${String(Math.floor((seconds % 3600) / 60)).padStart(2, '0')} min`;
		return `${Math.floor(seconds / 60)} min ${String(seconds % 60).padStart(2, '0')} s`;
	}

	function waiting(device: DeviceProgress): number {
		return device.output.reduce((sum, slot) => sum + slot.amount, 0);
	}
</script>

<main class="page wide">
	<h1 class="title">Workshop</h1>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if workshop === null}
		<p class="muted">Asking the world…</p>
	{:else if workshop.stations.length === 0 && workshop.devices.length === 0}
		<section class="panel"><p class="muted">This Master has built no crafting station yet.</p></section>
	{:else}
		<div class="columns">
			{#each workshop.devices as device (device.id)}
				<section class="panel rise">
					<h2>{stationName(device.kind)}</h2>
					{#if device.pause}<p class="muted small">Stands still: {DEVICE_PAUSE_TEXT[device.pause] ?? device.pause.toLowerCase()}</p>{/if}

					{#each device.inputs as input, i (i)}
						<div class="line">
							{#if input.item}<ItemIcon item={input.item} size={28} />{/if}
							<span class="what">{input.item ? itemName(input.item) : 'Empty'}</span>
							<span class="muted small">{input.amount}/{input.capacity}</span>
						</div>
					{/each}

					{#if device.jobReadyAtEpochMs != null}
						<div class="line">
							<span class="what">Working</span>
							<span class="muted small">{timeLeft(device)} left</span>
						</div>
						<progress max="100" value={progress(device)}></progress>
					{/if}

					{#if device.outputCapacity > 0}
						<div class="label">Ready to take: {waiting(device)}/{device.outputCapacity}</div>
						{#if device.output.length === 0}<p class="muted small">Nothing yet.</p>{/if}
						{#each device.output as slot, i (i)}
							<div class="line">
								{#if slot.item}<ItemIcon item={slot.item} size={28} />{/if}
								<span class="what">{slot.amount} × {slot.item ? itemName(slot.item) : '?'}</span>
							</div>
						{/each}
					{/if}
				</section>
			{/each}
			{#each workshop.stations as station (station.id)}
				{@const pick = picks[station.id]}
				<section class="panel rise">
					<h2>{stationName(station.kind)}</h2>
					{#if station.pause}<p class="muted small">Paused: {PAUSE_TEXT[station.pause] ?? station.pause.toLowerCase()}</p>{/if}

					<label class="field">
						<span class="label">Worked by</span>
						<select value={workerValue(station)} disabled={busy === station.id} onchange={(e) => setWorker(station, e.currentTarget.value)}>
							<option value="owner">You, when you are there</option>
							<option value="any">Any free crafter</option>
							{#each bestias as b (b.id)}<option value={String(b.id)}>{bestiaName(b)}</option>{/each}
						</select>
					</label>

					<div class="label">Queue</div>
					{#if station.queue.length === 0}
						<p class="muted small">Nothing queued.</p>
					{/if}
					{#each station.queue as line, i (i)}
						<div class="line">
							{#if line.item}<ItemIcon item={line.item} size={28} />{/if}
							<span class="what">{line.item ? itemName(line.item) : `Recipe ${line.recipeId}`}</span>
							<span class="muted small">{line.done}/{line.amount}</span>
							<span class="moves">
								<button class="btn small" aria-label="Move up" disabled={i === 0 || busy === station.id} onclick={() => write(station, 'PUT', `/queue/${i}/position`, { to: i - 1 })}>↑</button>
								<button
									class="btn small"
									aria-label="Move down"
									disabled={i === station.queue.length - 1 || busy === station.id}
									onclick={() => write(station, 'PUT', `/queue/${i}/position`, { to: i + 1 })}>↓</button
								>
								<button class="btn small" aria-label="Cancel" disabled={busy === station.id} onclick={() => write(station, 'DELETE', `/queue/${i}`, undefined)}>×</button>
							</span>
						</div>
					{/each}

					{#if !station.hasChest}
						<p class="muted small">No chest beside it. From afar a station can only be paid from a chest next to it.</p>
					{:else if station.affordable.length === 0}
						<p class="muted small">The chest beside it holds nothing it can make.</p>
					{:else if pick}
						<div class="add">
							<select bind:value={pick.recipeId}>
								<option value={null}>Add to queue…</option>
								{#each station.affordable as recipe (recipe.recipeId)}
									<option value={recipe.recipeId}>{itemName(recipe.item)} (up to {recipe.most})</option>
								{/each}
							</select>
							<input class="amount" type="number" min="1" max="99" bind:value={pick.amount} aria-label="How many" />
							<button class="btn primary" disabled={pick.recipeId == null || busy === station.id} onclick={() => queue(station)}>Queue</button>
						</div>
					{/if}
					{#if note[station.id]}<p class="muted small">{note[station.id]}</p>{/if}
				</section>
			{/each}
		</div>
	{/if}
</main>

<style>
	.title {
		margin-bottom: 0.8rem;
	}

	select,
	input {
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
		margin: 0.6rem 0 0.8rem;
	}

	.line,
	.add {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.5rem;
		margin: 0.35rem 0;
	}

	.what {
		flex: 1;
	}

	.moves {
		display: flex;
		gap: 0.25rem;
	}

	.amount {
		width: 4.5rem;
	}

	.small {
		font-size: 0.85rem;
	}

	progress {
		width: 100%;
		height: 0.5rem;
		accent-color: var(--accent, #8fb3e0);
	}
</style>
