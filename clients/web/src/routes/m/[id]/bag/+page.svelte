<script lang="ts">
	import { page } from '$app/state';
	import { getJson, sendJson } from '#lib/api/client.ts';
	import type { Bestia, Holder, Slot } from '#lib/api/model.ts';
	import Detail from '#lib/components/Detail.svelte';
	import Icon from '#lib/components/Icon.svelte';
	import ItemIcon from '#lib/components/ItemIcon.svelte';
	import { chartRefusal } from '#lib/charts.ts';
	import { guarded } from '#lib/guard.ts';
	import { itemDescription, itemName, speciesName } from '#lib/names.ts';

	const masterId = $derived(Number(page.params.id));
	let holders = $state<Holder[] | null>(null);
	/** The species of each Bestia by id, for the one that has no name of its own. */
	let species = $state<Record<number, string>>({});
	let failure = $state<string | null>(null);
	let open = $state<string | null>(null);
	const picked = $derived.by(() => {
		for (const holder of holders ?? []) {
			const slot = goods(holder).find((_, i) => slotId(holder, i) === open);
			if (slot) return { holder, slot };
		}
		return null;
	});
	/** The chart picked to join with the open one. */
	let mergeWith = $state<number | null>(null);
	let chartNote = $state<string | null>(null);
	let busy = $state(false);

	$effect(() => {
		load(masterId);
	});

	function load(id: number) {
		guarded(() => Promise.all([getJson<Holder[]>(`/v1/web-client/masters/${id}/inventory`), getJson<Bestia[]>(`/v1/web-client/masters/${id}/bestias`)]))
			.then(([h, roster]) => {
				species = Object.fromEntries(roster.map((b) => [b.id, speciesName(b.species)]));
				holders = h;
			})
			.catch((e) => (failure = e instanceof Error ? e.message : String(e)));
	}

	/** What is shown as slots: the gold is a figure of its own. */
	function goods(holder: Holder): Slot[] {
		return holder.slots.filter((s) => s.item !== 'gold_coin');
	}

	function slotId(holder: Holder, index: number): string {
		return `${holder.kind}-${holder.id}-${index}`;
	}

	function fullName(slot: Slot): string {
		return itemName(slot.item) + (slot.upgradeLevel > 0 ? ` +${slot.upgradeLevel}` : '');
	}

	function gold(holder: Holder): number {
		return holder.slots.filter((s) => s.item === 'gold_coin').reduce((sum, s) => sum + s.amount, 0);
	}

	/** The master's own charts other than [slot]: what it can be joined with. */
	function otherCharts(holder: Holder, slot: Slot): Slot[] {
		return holder.slots.filter((s) => s.item === 'chart' && s.uniqueId !== 0 && s.uniqueId !== slot.uniqueId);
	}

	function pick(id: string | null) {
		open = open === id ? null : id;
		mergeWith = null;
		chartNote = null;
	}

	async function chartOrder(path: string, body: unknown, done: string) {
		busy = true;
		chartNote = null;
		try {
			await guarded(() => sendJson<void>('POST', `/v1/web-client/masters/${masterId}/charts/${path}`, body, { 'Idempotency-Key': crypto.randomUUID() }));
			chartNote = done;
			open = null;
			load(masterId);
		} catch (e) {
			chartNote = chartRefusal(e);
		} finally {
			busy = false;
		}
	}
</script>

<main class="page wide">
	<h1 class="title">Bags</h1>
	{#if chartNote}<p class="muted">{chartNote}</p>{/if}

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if holders === null}
		<p class="muted">Asking the world…</p>
	{:else}
		<div class="split">
			<div class="columns">
				{#each holders as holder (holder.kind + holder.id)}
					<section class="panel rise">
						<div class="head">
							<h2>{holder.kind === 'MASTER' ? 'Carried' : (holder.name ?? species[holder.id] ?? 'Bestia')}</h2>
							<span class="coin"><Icon name="coin" size={18} /> {gold(holder)}</span>
						</div>
						{#if goods(holder).length === 0}
							<p class="muted">Empty.</p>
						{:else}
							<ul>
								{#each goods(holder) as slot, i (i)}
									{@const id = slotId(holder, i)}
									<li>
										<button
											class="slot"
											class:chosen={open === id}
											class:worn={slot.equippedIn}
											title={fullName(slot)}
											aria-label={`${slot.amount > 1 ? `${slot.amount} ` : ''}${fullName(slot)}${slot.equippedIn ? ', worn' : ''}`}
											aria-pressed={open === id}
											onclick={() => pick(id)}
										>
											<ItemIcon item={slot.item} size={40} />
											{#if slot.upgradeLevel > 0}<span class="upgrade">+{slot.upgradeLevel}</span>{/if}
											{#if slot.amount > 1}<span class="amount">{slot.amount}</span>{/if}
										</button>
									</li>
								{/each}
							</ul>
						{/if}
					</section>
				{/each}
			</div>

			<Detail open={picked !== null} hint="Pick an item to read about it." label="Item" onclose={() => pick(null)}>
				{#if picked}
					{@const { holder, slot } = picked}
					<div class="item">
						<ItemIcon item={slot.item} size={64} />
						<div>
							<h2>{fullName(slot)}</h2>
							<p class="muted">
								{slot.amount > 1 ? `×${slot.amount}` : ''}
								{#if slot.equippedIn}<span class="chip">worn</span>{/if}
							</p>
						</div>
					</div>
					<div class="about">
						{#if slot.maxDurability > 0}<p class="muted">Durability {slot.durability} / {slot.maxDurability}</p>{/if}
						<p>{itemDescription(slot.item) ?? ''}</p>
					</div>
					{#if holder.kind === 'MASTER' && slot.item === 'chart' && slot.uniqueId !== 0}
						{@const others = otherCharts(holder, slot)}
						<div class="chart-actions">
							{#if others.length > 0}
								<label>
									Join with
									<select bind:value={mergeWith} disabled={busy}>
										<option value={null}>pick a chart…</option>
										{#each others as other (other.uniqueId)}
											<option value={other.uniqueId}>{itemName(other.item)} #{other.uniqueId}</option>
										{/each}
									</select>
								</label>
								<button
									class="btn"
									disabled={busy || mergeWith === null}
									onclick={() => chartOrder('merge', { firstUniqueId: slot.uniqueId, secondUniqueId: mergeWith }, 'The charts are joined into a new one.')}
									>Merge</button
								>
							{/if}
							<button class="btn" disabled={busy} onclick={() => chartOrder(`${slot.uniqueId}/copy`, {}, 'The chart is copied.')}>Copy</button>
						</div>
					{/if}
				{/if}
			</Detail>
		</div>
	{/if}
</main>

<style>
	.title {
		margin-bottom: 0.8rem;
	}

	.head {
		display: flex;
		justify-content: space-between;
		align-items: center;
		margin-bottom: 0.6rem;
	}

	.coin {
		display: inline-flex;
		align-items: center;
		gap: 0.3rem;
		font-family: var(--label);
		font-weight: 600;
		color: var(--warn);
	}

	ul {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(3.4rem, 1fr));
		gap: 0.4rem;
		list-style: none;
		margin: 0;
		padding: 0;
	}

	.slot {
		position: relative;
		display: grid;
		place-items: center;
		width: 100%;
		aspect-ratio: 1;
		padding: 0;
		border: 1px solid var(--edge);
		border-radius: 0.45rem;
		background: #171310;
		cursor: pointer;
	}

	.slot.worn {
		border-color: var(--brass-dim);
		background: #2a2118;
	}

	.slot.chosen {
		border-color: var(--brass);
		box-shadow: 0 0 0 1px var(--brass);
	}

	.amount,
	.upgrade {
		position: absolute;
		font-family: var(--label);
		font-weight: 600;
		font-size: 0.75rem;
		line-height: 1;
		text-shadow: 0 0 3px #000, 0 0 3px #000, 0 0 3px #000;
	}

	.amount {
		right: 0.25rem;
		bottom: 0.25rem;
	}

	.upgrade {
		top: 0.25rem;
		left: 0.25rem;
		color: var(--brass);
	}

	.item {
		display: flex;
		align-items: center;
		gap: 0.9rem;
	}

	.item p {
		margin: 0.2rem 0 0;
	}

	.about {
		white-space: pre-line;
		font-size: 0.95rem;
	}

	.about p {
		margin: 0.6rem 0 0;
	}

	.chart-actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.5rem;
		margin-top: 0.8rem;
	}
</style>
