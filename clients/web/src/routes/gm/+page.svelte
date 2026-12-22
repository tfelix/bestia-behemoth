<script lang="ts">
	import { onMount } from 'svelte';
	import { age } from '#lib/age.ts';
	import type { BugReportSummary, GmAccess } from '#lib/api/model.ts';
	import { guarded } from '#lib/guard.ts';
	import { actOnAccount, banHours, bugReports, gmAccess, isAnyGm, kindLabel, refusal, statusLabel } from '#lib/gm.ts';
	import { ApiError } from '#lib/api/client.ts';

	let access = $state<GmAccess | null>(null);
	let reports = $state<BugReportSummary[]>([]);
	let page = $state(0);
	let hasMore = $state(false);
	let loading = $state(false);
	let failure = $state<string | null>(null);

	let accountId = $state('');
	let note = $state('');
	let hours = $state('');
	let acting = $state(false);
	let result = $state<string | null>(null);
	const now = Date.now();

	const accountOk = $derived(/^\d+$/.test(accountId.trim()) && note.trim().length > 0 && banHours(hours) !== undefined);

	async function loadReports() {
		loading = true;
		try {
			const next = await guarded(() => bugReports(page));
			reports = page === 0 ? next.reports : [...reports, ...next.reports];
			hasMore = next.hasMore;
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		} finally {
			loading = false;
		}
	}

	async function act(action: 'kick' | 'ban') {
		acting = true;
		result = null;
		try {
			const id = Number(accountId.trim());
			await guarded(() => actOnAccount(action, id, note.trim(), action === 'ban' ? banHours(hours) ?? null : null));
			result = action === 'kick' ? `Account ${id} was kicked.` : `Account ${id} was banned.`;
			note = '';
		} catch (e) {
			result = e instanceof ApiError ? e.message : refusal(0);
		} finally {
			acting = false;
		}
	}

	onMount(async () => {
		try {
			access = await guarded(gmAccess);
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
			return;
		}
		if (access.bugReports) await loadReports();
	});
</script>

<main class="page">
	<header class="top">
		<a href="/settings" class="back">‹ Settings</a>
		<h1>Game master</h1>
	</header>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if access === null}
		<p class="muted">Asking the login server…</p>
	{:else if !isAnyGm(access)}
		<p class="muted">This account is not a game master.</p>
	{:else}
		{#if access.gameLog}
			<section class="panel rise">
				<h2>The running world</h2>
				<p class="muted">Follow what became of a master's things, or see who leads in what right now.</p>
				<div class="row">
					<a class="btn" href="/gm/log">Search the game log</a>
					<a class="btn" href="/gm/world">Current numbers</a>
				</div>
			</section>
		{/if}

		{#if access.bugReports}
			<section class="panel rise">
				<h2>Bug reports</h2>
				{#if reports.length === 0 && !loading}
					<p class="muted">No reports yet.</p>
				{/if}
				{#each reports as report (report.id)}
					<a class="report" href="/gm/bug-reports/{report.id}">
						<div class="meta">
							<span class="chip">#{report.id}</span>
							<span class="chip">{kindLabel(report.kind)}</span>
							<span class="chip" class:bad={report.status === 'FAILED'}>{statusLabel(report.status)}</span>
							<span class="muted small">{age(report.createdAtEpochMs, now)}</span>
						</div>
						<p>{report.preview}</p>
					</a>
				{/each}
				{#if hasMore}
					<button
						class="btn"
						disabled={loading}
						onclick={() => {
							page += 1;
							void loadReports();
						}}>Older reports</button
					>
				{/if}
			</section>
		{/if}

		{#if access.kick || access.ban}
			<section class="panel rise">
				<h2>Account</h2>
				<p class="muted">The account number is in a report's details. A note is required and is kept with the action.</p>
				<label class="field">
					<span class="label">Account number</span>
					<input type="text" inputmode="numeric" bind:value={accountId} />
				</label>
				<label class="field">
					<span class="label">Note</span>
					<textarea rows="2" bind:value={note}></textarea>
				</label>
				{#if access.ban}
					<label class="field">
						<span class="label">Ban for hours (empty bans for good)</span>
						<input type="text" inputmode="numeric" bind:value={hours} />
					</label>
				{/if}
				<div class="row">
					{#if access.kick}<button class="btn" disabled={acting || !accountOk} onclick={() => act('kick')}>Kick</button>{/if}
					{#if access.ban}<button class="btn primary" disabled={acting || !accountOk} onclick={() => act('ban')}>Ban</button>{/if}
				</div>
				{#if result}<p class="muted">{result}</p>{/if}
			</section>
		{/if}
	{/if}
</main>

<style>
	.top {
		display: grid;
		gap: 0.3rem;
		margin-bottom: 1rem;
	}

	.back {
		font-family: var(--label);
		font-weight: 600;
		color: var(--muted);
	}

	.report {
		display: block;
		padding: 0.6rem 0;
		border-top: 1px solid var(--edge);
		color: inherit;
		text-decoration: none;
	}

	.report p {
		margin: 0.3rem 0 0;
		overflow-wrap: anywhere;
	}

	.meta {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.4rem;
	}

	.chip.bad {
		border-color: var(--bad);
		color: var(--bad);
	}

	.small {
		font-size: 0.8rem;
	}

	.field {
		display: grid;
		gap: 0.25rem;
		margin: 0.6rem 0;
	}

	input,
	textarea {
		padding: 0.5rem;
		border: 1px solid var(--edge);
		border-radius: 0.4rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}

	.row {
		display: flex;
		flex-wrap: wrap;
		gap: 0.6rem;
		margin: 0.6rem 0;
	}
</style>
