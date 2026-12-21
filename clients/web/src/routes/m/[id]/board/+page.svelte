<script lang="ts">
	import { page } from '$app/state';
	import { age } from '#lib/age.ts';
	import { ApiError, getJson, sendJson } from '#lib/api/client.ts';
	import type { Board, Catalog, Commission, CommissionOrder } from '#lib/api/model.ts';
	import { commissionRefusal, commissionTitle, KIND_NAMES, POST_KINDS, routeLink, RUNS, type PostKind } from '#lib/board.ts';
	import { guarded } from '#lib/guard.ts';
	import { itemName, speciesName } from '#lib/names.ts';

	const masterId = $derived(Number(page.params.id));
	const path = $derived(`/v1/web-client/masters/${masterId}/commissions`);

	let board = $state<Board | null>(null);
	let catalog = $state<Catalog | null>(null);
	let failure = $state<string | null>(null);
	let note = $state<string | null>(null);
	let busy = $state(false);
	let now = $state(Date.now());

	let posting = $state(false);
	let kind = $state<PostKind>('GATHER');
	let subject = $state('');
	let amount = $state(10);
	let coins = $state(10);
	let days = $state(3);
	let destination = $state<number | null>(null);
	let jobHours = $state(6);
	/** Who acts: null for the master at its home town's board, else one of its bestias at the board it stands at. */
	let actor = $state<number | null>(null);
	const actorQuery = $derived(actor === null ? '' : `?bestiaId=${actor}`);
	// Kept until the commission is surely posted or surely refused, so posting again after a timeout cannot pay twice.
	let key = crypto.randomUUID();

	const groups = $derived.by(() => {
		const all = board?.commissions ?? [];
		return [
			{ title: 'Signed by you', items: all.filter((c) => c.role === 'ACCEPTED') },
			{ title: 'Open on the boards', items: all.filter((c) => c.role === 'OFFERED') },
			{ title: 'Posted by you', items: all.filter((c) => c.role === 'POSTED') }
		];
	});

	async function load(id: number) {
		try {
			const loaded = await guarded(() => getJson<Board>(`/v1/web-client/masters/${id}/commissions`));
			if (id === masterId) board = loaded;
			failure = null;
		} catch (e) {
			failure = String((e as Error).message);
		}
	}

	$effect(() => {
		const id = masterId;
		board = null;
		void load(id);
	});

	$effect(() => {
		void getJson<Catalog>('/v1/web-client/catalog').then((it) => (catalog = it));
		const timer = setInterval(() => (now = Date.now()), 60_000);
		return () => clearInterval(timer);
	});

	/** The catalog id of what the poster typed: an item for a Gather, a species for a Bounty. */
	function subjectId(): number | null {
		const wanted = subject.trim().toLowerCase();
		if (kind === 'GATHER' || kind === 'TRANSPORT') {
			return catalog?.items.find((it) => itemName(it.identifier).toLowerCase() === wanted)?.id ?? null;
		}
		if (kind === 'BOUNTY') return catalog?.bestias.find((it) => speciesName(it.identifier).toLowerCase() === wanted)?.id ?? null;
		return null;
	}

	function pay(c: Commission): string {
		const gold = c.coinsEach > 0 ? `${c.coinsEach} gold each` : `${c.coins} gold`;
		return c.exp > 0 ? `${gold}, ${c.exp} EXP` : gold;
	}

	async function act(method: 'PUT' | 'DELETE' | 'POST', url: string, body: unknown, done: string) {
		if (busy) return;
		busy = true;
		note = null;
		try {
			const headers = method === 'POST' ? { 'Idempotency-Key': key } : undefined;
			await guarded(() => sendJson<void>(method, url, body, headers));
			key = crypto.randomUUID();
			note = done;
			posting = false;
			await load(masterId);
		} catch (e) {
			if (e instanceof ApiError && e.status === 504) {
				note = 'No answer yet - try again to make sure.';
			} else {
				key = crypto.randomUUID();
				note = (e instanceof ApiError && commissionRefusal(e.status)) || String((e as Error).message);
			}
		} finally {
			busy = false;
		}
	}

	function post(e: SubmitEvent) {
		e.preventDefault();
		const id = subjectId();
		const perUnit = kind === 'GATHER' || kind === 'BOUNTY';
		const travels = kind === 'TRANSPORT' || kind === 'BODYGUARD';
		const order: CommissionOrder = {
			kind,
			days,
			amount: perUnit || kind === 'TRANSPORT' ? amount : 1,
			coinsEach: perUnit ? coins : 0,
			reward: perUnit ? 0 : coins,
			itemId: kind === 'GATHER' || kind === 'TRANSPORT' ? (id ?? undefined) : undefined,
			speciesId: kind === 'BOUNTY' ? (id ?? undefined) : undefined,
			targetName: kind === 'OUTLAW' ? subject.trim() : undefined,
			destination: travels ? (destination ?? undefined) : undefined,
			jobMinutes: travels ? jobHours * 60 : undefined,
			playerBestiaId: actor ?? undefined
		};
		void act('POST', path, order, 'Posted. Every board shows it now.');
	}

	const ready = $derived(
		kind === 'BODYGUARD'
			? destination !== null
			: kind === 'OUTLAW'
				? subject.trim().length > 0
				: subjectId() !== null && (kind !== 'TRANSPORT' || destination !== null)
	);
</script>

<main class="page wide">
	<div class="head">
		<h1 class="title">Commissions</h1>
		{#if !posting}<button class="btn" onclick={() => (posting = true)}>Post</button>{/if}
	</div>
	<label class="actor">
		Act as
		<select bind:value={actor} aria-label="Act as">
			<option value={null}>You, at the board of your home town</option>
			{#each board?.workers ?? [] as worker (worker.playerBestiaId)}
				<option value={worker.playerBestiaId}>{worker.name}, at the board of {worker.placeName}</option>
			{/each}
		</select>
	</label>
	<p class="muted small">
		{actor === null
			? 'The gold comes from your bag.'
			: 'Your Bestia works it in its own name: it pays from its own coins first, then yours, and it earns the reward.'}
	</p>

	{#if posting}
		<form class="panel composer" onsubmit={post}>
			<select bind:value={kind} aria-label="Kind">
				{#each POST_KINDS as k (k)}<option value={k}>{KIND_NAMES[k]}</option>{/each}
			</select>
			{#if kind === 'TRANSPORT'}
				<input bind:value={subject} placeholder="Item name" aria-label="What" autocomplete="off" />
				<label>How many <input type="number" min="1" bind:value={amount} /></label>
			{/if}
			{#if kind === 'BODYGUARD' || kind === 'TRANSPORT'}
				<select bind:value={destination} aria-label="To">
					<option value={null}>To which town?</option>
					{#each board?.destinations ?? [] as town (town.settlement)}<option value={town.settlement}>{town.name}</option>{/each}
				</select>
				<label>Job time (hours) <input type="number" min="1" max="72" bind:value={jobHours} /></label>
			{:else}
				<input
					bind:value={subject}
					placeholder={kind === 'GATHER' ? 'Item name' : kind === 'BOUNTY' ? 'Species name' : "The outlaw's name"}
					aria-label="What"
					autocomplete="off"
				/>
			{/if}
			{#if kind === 'GATHER' || kind === 'BOUNTY'}
				<label>How many <input type="number" min="1" bind:value={amount} /></label>
				<label>Gold each <input type="number" min="1" bind:value={coins} /></label>
			{:else}
				<label>Reward (gold) <input type="number" min="1" bind:value={coins} /></label>
			{/if}
			<select bind:value={days} aria-label="On the boards for">
				{#each RUNS as run (run)}<option value={run}>{run} day{run === 1 ? '' : 's'} on the boards</option>{/each}
			</select>
			<div class="actions">
				<button type="button" class="btn" onclick={() => (posting = false)}>Cancel</button>
				<button class="btn primary" disabled={busy || !ready}>{busy ? 'Posting…' : 'Post'}</button>
			</div>
		</form>
	{/if}
	{#if note}<p class="muted small">{note}</p>{/if}

	{#if failure}
		<p class="muted">{failure}</p>
	{:else if board === null}
		<p class="muted">Reading the boards…</p>
	{:else}
		<div class="columns">
			{#each groups as group (group.title)}
				{#if group.items.length > 0}
					<section class="panel">
						<h2 class="label">{group.title}</h2>
						{#each group.items as c (c.questId)}
							<article class="commission">
								<strong>{commissionTitle(c.titleKey, c.titleArgs)}{c.workerName ? ` (${c.workerName})` : ''}</strong>
								<span class="muted small">
									{KIND_NAMES[c.kind] ?? c.kind} · Lv {c.suggestedLevel} · {pay(c)}
									{#if c.required > 1} · {c.progress} / {c.required}{/if}
								</span>
								<span class="muted small">
									{c.status === 'OPEN' || c.status === 'CLOSING' ? `Ends ${age(c.deadlineEpochMs, now)}` : c.status.toLowerCase()}
									{#if c.assigned} · {c.taken ? 'taken' : `collateral ${c.stake} gold`}{/if}
								</span>
								<div class="actions">
									{#if c.role === 'OFFERED' && c.status === 'OPEN' && !c.taken}
										<button class="btn" disabled={busy} onclick={() => act('PUT', `${path}/${c.questId}/sign${actorQuery}`, {}, 'Signed.')}>
											Sign{c.assigned ? ` (${c.stake} gold collateral)` : ''}
										</button>
									{/if}
									{#if c.role === 'POSTED' && c.status === 'OPEN'}
										<button class="btn" disabled={busy} onclick={() => act('PUT', `${path}/${c.questId}/withdraw`, {}, 'Withdrawn.')}>
											{c.taken ? 'Call off (pays the reward)' : 'Withdraw'}
										</button>
									{/if}
									{#if c.role === 'ACCEPTED' && c.workerBestiaId != null && c.destinationEastMetres != null && c.destinationNorthMetres != null}
										<a
											class="btn"
											href={routeLink(masterId, c.workerBestiaId, c.destinationEastMetres, c.destinationNorthMetres, c.destinationName ?? '')}
										>
											Plan route to {c.destinationName}
										</a>
									{/if}
									{#if c.role === 'ACCEPTED'}
										<button class="btn" disabled={busy} onclick={() => act('DELETE', `${path}/${c.questId}`, undefined, 'Given up.')}>
											{c.assigned && (c.status === 'OPEN' || c.status === 'CLOSING') ? 'Give up (loses the collateral)' : 'Drop'}
										</button>
									{/if}
								</div>
							</article>
						{/each}
					</section>
				{/if}
			{/each}
		</div>
	{/if}
</main>

<style>
	.head {
		display: flex;
		align-items: center;
		justify-content: space-between;
		margin-bottom: 0.4rem;
	}
	.title {
		margin: 0;
	}
	.composer {
		display: grid;
		gap: 0.5rem;
	}
	.composer input,
	.composer select {
		min-height: 2.75rem;
		padding: 0.5rem 0.75rem;
		border: 1px solid var(--edge);
		border-radius: 0.5rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}
	.actor {
		display: grid;
		gap: 0.25rem;
		margin-bottom: 0.25rem;
	}
	.actor select {
		min-height: 2.75rem;
		padding: 0.5rem 0.75rem;
		border: 1px solid var(--edge);
		border-radius: 0.5rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}
	.composer label {
		display: grid;
		gap: 0.25rem;
	}
	.actions {
		display: flex;
		align-items: center;
		justify-content: flex-end;
		gap: 0.5rem;
	}
	.commission {
		display: grid;
		gap: 0.15rem;
		padding: 0.5rem 0;
	}
	.commission + .commission {
		border-top: 1px solid var(--edge);
	}
</style>
