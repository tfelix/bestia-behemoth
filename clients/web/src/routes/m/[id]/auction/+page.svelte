<script lang="ts">
	import { untrack } from 'svelte';
	import { page } from '$app/state';
	import { ApiError, getJson, sendOnce } from '#lib/api/client.ts';
	import type { AuctionHouseView, AuctionListing, AuctionOrder } from '#lib/api/model.ts';
	import ItemIcon from '#lib/components/ItemIcon.svelte';
	import { guarded } from '#lib/guard.ts';
	import { auctionRefusal } from '#lib/mail.ts';
	import { itemName } from '#lib/names.ts';

	const masterId = $derived(Number(page.params.id));

	let house = $state<AuctionHouseView | null>(null);
	// The bestia that stands at an auction house for the master. Nothing can be done without one.
	let actor = $state<number | null>(null);
	let mine = $state(false);
	let pageNo = $state(0);
	let failure = $state<string | null>(null);
	let note = $state<string | null>(null);
	let acting = $state(false);
	let bids = $state<Record<number, number>>({});

	let listing = $state(false);
	let listItem = $state<number | null>(null);
	let listAmount = $state(1);
	let listPrice = $state(1);
	let listDays = $state(0);

	async function load() {
		const query = new URLSearchParams({ mine: String(mine), page: String(pageNo) });
		if (actor !== null) query.set('bestiaId', String(actor));
		try {
			house = await guarded(() => getJson<AuctionHouseView>(`/v1/web-client/masters/${masterId}/auction?${query}`));
			failure = null;
		} catch (e) {
			failure = String((e as Error).message);
		}
	}

	$effect(() => {
		void masterId;
		// Untracked, because each choice loads by itself when it is made.
		untrack(() => void load());
	});

	/** What one action needs; the rest of the order stays at its zero. */
	type Act = Partial<Omit<AuctionOrder, 'playerBestiaId' | 'action'>> & { action: AuctionOrder['action'] };

	async function act(order: Act, done: string) {
		if (actor === null || acting) return;
		acting = true;
		note = null;
		try {
			const full: AuctionOrder = { listingId: 0, playerItemId: 0, amount: 0, price: 0, days: 0, ...order, playerBestiaId: actor };
			await guarded(() => sendOnce<void>('POST', `/v1/web-client/masters/${masterId}/auction/act`, full));
			note = done;
		} catch (e) {
			note = (e instanceof ApiError && auctionRefusal(e.status)) || String((e as Error).message);
		} finally {
			acting = false;
		}
		await load();
	}

	function buyOrBid(row: AuctionListing) {
		if (row.bid) {
			const amount = bids[row.listingId] ?? row.bid.nextMin;
			void act({ action: 'BID', listingId: row.listingId, price: amount }, `Bid ${amount} gold.`);
		} else {
			void act({ action: 'BUY', listingId: row.listingId }, `Bought ${itemName(row.item)}. It is in your Bestia's bag.`);
		}
	}

	function list(e: SubmitEvent) {
		e.preventDefault();
		if (listItem === null) return;
		void act({ action: 'LIST', playerItemId: listItem, amount: listAmount, price: listPrice, days: listDays }, 'Listed.');
		listing = false;
	}
</script>

<main class="page">
	<div class="head">
		<h1 class="title">Auction</h1>
		<a class="btn" href={`/m/${masterId}/mail`}>Mail</a>
	</div>

	{#if failure}
		<p class="muted">{failure}</p>
	{:else if house === null}
		<p class="muted">Asking at the auction houses…</p>
	{:else if house.workers.length === 0}
		<p class="muted">None of your Bestias stands at an auction house. Walk one there to trade through it.</p>
	{:else}
		<label class="actor">
			Act as
			<select bind:value={actor} onchange={() => void load()} aria-label="Act as">
				<option value={null}>Pick a Bestia</option>
				{#each house.workers as worker (worker.playerBestiaId)}
					<option value={worker.playerBestiaId}>{worker.name}, at the auction house of {worker.houseName}</option>
				{/each}
			</select>
		</label>
		<p class="muted small">Your Bestia trades from its own bag. Won auctions and refunds come to your mailbox.</p>
	{/if}

	{#if actor !== null && house?.houseName}
		<div class="actions">
			<label class="small"><input type="checkbox" bind:checked={mine} onchange={() => void load()} /> Only my listings</label>
			{#if !listing}<button class="btn" onclick={() => (listing = true)}>List an item</button>{/if}
			{#if house.till != null}
				<button class="btn" onclick={() => act({ action: 'TILL' }, 'The till is in your Bestia\'s bag.')}>
					Empty the till ({house.till} gold)
				</button>
			{/if}
		</div>

		{#if listing}
			<form class="panel composer" onsubmit={list}>
				<select bind:value={listItem} aria-label="Item">
					{#each house.bag as line (line.playerItemId)}
						<option value={line.playerItemId}>{itemName(line.item)} (has {line.amount})</option>
					{/each}
				</select>
				<label class="small">Amount <input type="number" min="1" bind:value={listAmount} /></label>
				<label class="small">Price, or the starting bid <input type="number" min="1" bind:value={listPrice} /></label>
				<label class="small">
					Kind
					<select bind:value={listDays}>
						<option value={0}>Fixed price</option>
						<option value={1}>Auction, 1 day</option>
						<option value={2}>Auction, 2 days</option>
						<option value={5}>Auction, 5 days</option>
					</select>
				</label>
				<div class="actions">
					<button type="button" class="btn" onclick={() => (listing = false)}>Cancel</button>
					<button class="btn primary" disabled={listItem === null}>List</button>
				</div>
			</form>
		{/if}
		{#if note}<p class="muted small">{note}</p>{/if}

		<section class="panel">
			<h2 class="label">{house.houseName}</h2>
			{#each house.listings as row (row.listingId)}
				<article class="row">
					<ItemIcon item={row.item} size={40} />
					<span class="what">
						<strong>{row.amount} × {itemName(row.item)}</strong>
						<span class="muted small">Lv. {row.itemLevel} · {row.sellerName} · {row.townName}</span>
					</span>
					{#if mine}
						<button class="btn" onclick={() => act({ action: 'CANCEL', listingId: row.listingId }, 'Taken down.')}>Take down</button>
					{:else if row.bid}
						<span class="small">Bid {row.bid.current || '-'}, next {row.bid.nextMin}{row.bid.leading ? ', yours leads' : ''}</span>
						<input type="number" min={row.bid.nextMin} bind:value={bids[row.listingId]} aria-label="Bid" />
						<button class="btn" onclick={() => buyOrBid(row)}>Bid</button>
					{:else}
						<button class="btn" onclick={() => buyOrBid(row)}>Buy for {row.price}</button>
					{/if}
				</article>
			{:else}
				<p class="muted small">Nothing listed.</p>
			{/each}
			{#if house.pageCount > 1}
				<div class="actions">
					<button class="btn" disabled={pageNo === 0} onclick={() => ((pageNo -= 1), void load())}>Back</button>
					<span class="small">{pageNo + 1} / {house.pageCount}</span>
					<button class="btn" disabled={pageNo + 1 >= house.pageCount} onclick={() => ((pageNo += 1), void load())}>Next</button>
				</div>
			{/if}
		</section>
	{/if}
</main>

<style>
	.head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 0.8rem;
	}

	.title {
		margin: 0;
	}

	.actor,
	.actions,
	.row {
		display: flex;
		flex-wrap: wrap;
		gap: 0.5rem;
		align-items: center;
	}

	.composer {
		display: grid;
		gap: 0.5rem;
	}

	.what {
		display: grid;
		flex: 1 1 12rem;
	}

	.row {
		padding: 0.5rem 0;
		border-bottom: 1px solid var(--edge);
	}

	@media (min-width: 64rem) {
		.page {
			max-width: 60rem;
		}
	}
</style>
