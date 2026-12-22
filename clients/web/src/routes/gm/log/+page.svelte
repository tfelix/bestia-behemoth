<script lang="ts">
	import { onMount } from 'svelte';
	import { ApiError, getJson } from '#lib/api/client.ts';
	import type { Catalog, GameLogRow } from '#lib/api/model.ts';
	import { LOG_KINDS, logKindLabel, logText, NO_SEARCH, searchLog, type LogSearch } from '#lib/gameLog.ts';
	import { guarded } from '#lib/guard.ts';
	import { itemName } from '#lib/names.ts';

	let search = $state<LogSearch>({ ...NO_SEARCH });
	let itemText = $state('');
	/** The search the rows below belong to, so that older rows continue it whatever is typed meanwhile. */
	let shown = $state<LogSearch | null>(null);
	let rows = $state<GameLogRow[]>([]);
	let hasMore = $state(false);
	let loading = $state(false);
	let failure = $state<string | null>(null);
	let items = $state<{ identifier: string; name: string }[]>([]);

	onMount(async () => {
		const catalog = await guarded(() => getJson<Catalog>('/v1/web-client/catalog'));
		items = catalog.items
			.map(({ identifier }) => ({ identifier, name: itemName(identifier) }))
			.sort((a, b) => a.name.localeCompare(b.name));
	});

	/** What was typed or picked: a name, or an identifier. */
	function itemTyped(): string {
		const typed = itemText.trim().toLowerCase();
		return items.find((item) => item.name.toLowerCase() === typed)?.identifier ?? typed;
	}

	async function look(next: LogSearch, before?: GameLogRow) {
		loading = true;
		failure = null;
		try {
			const page = await guarded(() => searchLog(next, before));
			rows = before ? [...rows, ...page.rows] : page.rows;
			hasMore = page.hasMore;
			shown = next;
		} catch (e) {
			failure = e instanceof ApiError && e.status === 404 ? 'There is no such master or item.' : e instanceof Error ? e.message : String(e);
		} finally {
			loading = false;
		}
	}

	function submit(event: SubmitEvent) {
		event.preventDefault();
		void look({ ...search, item: itemTyped() });
	}

	/** Follow one copy, or one master, from a row that names it. */
	function follow(only: Partial<LogSearch>) {
		search = { ...NO_SEARCH, ...only };
		itemText = '';
		void look({ ...search });
	}

	const time = new Intl.DateTimeFormat(undefined, { dateStyle: 'short', timeStyle: 'medium' });
</script>

<main class="page wide">
	<header class="top">
		<a href="/gm" class="back">‹ Game master</a>
		<h1>Game log</h1>
		<p class="muted">What happened in the game, newest first. Fill in whatever you know; nothing at all shows the last day.</p>
	</header>

	<form class="panel rise" onsubmit={submit}>
		<div class="fields">
			<label><span class="label">Master</span><input type="text" autocomplete="off" bind:value={search.master} /></label>
			<label>
				<span class="label">Item</span>
				<input type="text" autocomplete="off" list="log-items" bind:value={itemText} />
			</label>
			<datalist id="log-items">
				{#each items as item (item.identifier)}<option value={item.name}></option>{/each}
			</datalist>
			<label><span class="label">Copy number</span><input type="text" inputmode="numeric" pattern="\d*" bind:value={search.instance} /></label>
			<label>
				<span class="label">What happened</span>
				<select bind:value={search.kind}>
					<option value="">Anything</option>
					{#each LOG_KINDS as kind (kind)}<option value={kind}>{logKindLabel(kind)}</option>{/each}
				</select>
			</label>
			<label><span class="label">From</span><input type="datetime-local" bind:value={search.from} /></label>
			<label><span class="label">To</span><input type="datetime-local" bind:value={search.to} /></label>
		</div>
		<button class="btn primary" disabled={loading}>{loading ? 'Searching…' : 'Search'}</button>
	</form>

	{#if failure}<p class="alert">{failure}</p>{/if}

	{#if shown && !failure}
		<section class="panel rise">
			{#if rows.length === 0}
				<p class="muted">Nothing in the log fits.</p>
			{:else}
				<div class="scroll">
					<table>
						<thead>
							<tr><th>When</th><th>Master</th><th>What</th><th>Details</th><th>By</th><th>Where</th></tr>
						</thead>
						<tbody>
							{#each rows as row (row.id)}
								<tr>
									<td class="when">{time.format(row.epochMs)}</td>
									<td>
										{#if row.masterName}
											<button class="link" onclick={() => follow({ master: row.masterName ?? '' })}>{row.masterName}</button>
											{#if row.accountId}<span class="muted small">account {row.accountId}</span>{/if}
										{/if}
									</td>
									<td>{logKindLabel(row.kind)}</td>
									<td>
										{logText(row)}
										{#if row.otherMasterName}
											<span class="muted">{logText(row) ? '· ' : ''}with</span>
											<button class="link" onclick={() => follow({ master: row.otherMasterName ?? '' })}>{row.otherMasterName}</button>
										{/if}
										{#if row.itemInstanceId}
											<button class="link small" onclick={() => follow({ instance: String(row.itemInstanceId) })}>copy {row.itemInstanceId}</button>
										{/if}
									</td>
									<td class="muted">{row.cause ?? ''}</td>
									<td class="where muted">{row.x != null ? `${row.x} ${row.y} ${row.z}` : ''}</td>
								</tr>
							{/each}
						</tbody>
					</table>
				</div>
				{#if hasMore}
					<button class="btn" disabled={loading} onclick={() => shown && look(shown, rows.at(-1))}>Older entries</button>
				{/if}
			{/if}
		</section>
	{/if}
</main>

<style>
	.top {
		display: grid;
		gap: 0.3rem;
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

	.fields {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(13rem, 1fr));
		gap: 0.75rem;
		margin-bottom: 0.9rem;
	}

	.fields label {
		display: grid;
		gap: 0.25rem;
		min-width: 0;
	}

	form + .alert,
	form + section {
		margin-top: 0.85rem;
	}

	.scroll {
		overflow-x: auto;
	}

	table {
		width: 100%;
		border-collapse: collapse;
		font-size: 0.9rem;
	}

	th {
		padding: 0.3rem 0.6rem 0.3rem 0;
		text-align: left;
		font-family: var(--label);
		font-size: 0.72rem;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}

	td {
		padding: 0.4rem 0.6rem 0.4rem 0;
		border-top: 1px solid var(--edge);
		vertical-align: top;
	}

	.when,
	.where {
		white-space: nowrap;
		font-variant-numeric: tabular-nums;
	}

	.link {
		padding: 0;
		border: 0;
		background: none;
		color: var(--brass);
		cursor: pointer;
		text-align: left;
	}

	.link:hover {
		text-decoration: underline;
	}

	.small {
		font-size: 0.8rem;
	}

	section .btn {
		margin-top: 0.9rem;
	}
</style>
