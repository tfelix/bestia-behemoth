<script lang="ts">
	import { page } from '$app/state';
	import { getJson, sendJson } from '#lib/api/client.ts';
	import type { Bestia, Holder, Slot } from '#lib/api/model.ts';
	import Icon from '#lib/components/Icon.svelte';
	import { chartRefusal } from '#lib/charts.ts';
	import { guarded } from '#lib/guard.ts';
	import { itemDescription, itemName, speciesName } from '#lib/names.ts';

	const masterId = $derived(Number(page.params.id));
	let holders = $state<Holder[] | null>(null);
	/** The species of each Bestia by id, for the one that has no name of its own. */
	let species = $state<Record<number, string>>({});
	let failure = $state<string | null>(null);
	let open = $state<string | null>(null);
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

	function gold(holder: Holder): number {
		return holder.slots.filter((s) => s.item === 'gold_coin').reduce((sum, s) => sum + s.amount, 0);
	}

	/** The master's own charts other than [slot]: what it can be joined with. */
	function otherCharts(holder: Holder, slot: Slot): Slot[] {
		return holder.slots.filter((s) => s.item === 'chart' && s.uniqueId !== 0 && s.uniqueId !== slot.uniqueId);
	}

	function toggle(id: string) {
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

<main class="page">
	<h1 class="title">Bags</h1>
	{#if chartNote}<p class="muted">{chartNote}</p>{/if}

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if holders === null}
		<p class="muted">Asking the world…</p>
	{:else}
		{#each holders as holder (holder.kind + holder.id)}
			<section class="panel rise">
				<div class="head">
					<h2>{holder.kind === 'MASTER' ? 'Carried' : (holder.name ?? species[holder.id] ?? 'Bestia')}</h2>
					<span class="coin"><Icon name="coin" size={18} /> {gold(holder)}</span>
				</div>
				{#if holder.slots.length === 0}
					<p class="muted">Empty.</p>
				{:else}
					<ul>
						{#each holder.slots.filter((s) => s.item !== 'gold_coin') as slot, i (i)}
							{@const id = `${holder.id}-${i}`}
							<li>
								<button class="row" onclick={() => toggle(id)} aria-expanded={open === id}>
									<span class="name">
										{itemName(slot.item)}{slot.upgradeLevel > 0 ? ` +${slot.upgradeLevel}` : ''}
										{#if slot.equippedIn}<span class="chip">worn</span>{/if}
									</span>
									<span class="amount">{slot.amount > 1 ? `×${slot.amount}` : ''}</span>
								</button>
								{#if open === id}
									<div class="detail muted">
										{#if slot.maxDurability > 0}<p>Durability {slot.durability} / {slot.maxDurability}</p>{/if}
										<p>{itemDescription(slot.item) ?? ''}</p>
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
									</div>
								{/if}
							</li>
						{/each}
					</ul>
				{/if}
			</section>
		{/each}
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
		margin-bottom: 0.4rem;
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
		list-style: none;
		margin: 0;
		padding: 0;
	}

	li + li {
		border-top: 1px solid rgb(58 50 44 / 60%);
	}

	.row {
		display: flex;
		width: 100%;
		justify-content: space-between;
		align-items: center;
		padding: 0.55rem 0;
		border: 0;
		background: none;
		text-align: left;
		cursor: pointer;
	}

	.name {
		display: inline-flex;
		align-items: center;
		gap: 0.5rem;
	}

	.amount {
		font-family: var(--label);
		font-weight: 600;
		color: var(--muted);
	}

	.detail {
		padding: 0 0 0.6rem;
		white-space: pre-line;
		font-size: 0.9rem;
	}

	.detail p {
		margin: 0.2rem 0;
	}

	.chart-actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.5rem;
		margin-top: 0.5rem;
	}

</style>
