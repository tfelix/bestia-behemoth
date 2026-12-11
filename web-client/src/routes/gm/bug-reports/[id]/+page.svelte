<script lang="ts">
	import { onMount } from 'svelte';
	import { page } from '$app/state';
	import { age } from '#lib/age.ts';
	import type { BugReportDetail } from '#lib/api/model.ts';
	import { guarded } from '#lib/guard.ts';
	import { banSender, bugReport, kindLabel, statusLabel } from '#lib/gm.ts';

	const id = $derived(Number(page.params.id));

	let report = $state<BugReportDetail | null>(null);
	let failure = $state<string | null>(null);
	let busy = $state(false);
	const now = Date.now();

	onMount(async () => {
		try {
			report = await guarded(() => bugReport(id));
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	});

	async function ban() {
		busy = true;
		try {
			report = await guarded(() => banSender(id));
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		} finally {
			busy = false;
		}
	}
</script>

<main class="page">
	<header class="top">
		<a href="/gm" class="back">‹ Game master</a>
		<h1>Report #{id}</h1>
	</header>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if report === null}
		<p class="muted">Loading…</p>
	{:else}
		<section class="panel rise">
			<div class="meta">
				<span class="chip">{kindLabel(report.kind)}</span>
				<span class="chip">{statusLabel(report.status)}</span>
				<span class="muted">{age(report.createdAtEpochMs, now)}</span>
			</div>
			<p class="text">{report.text}</p>
		</section>

		<section class="panel rise">
			<h2>Sender</h2>
			<dl>
				<dt class="label">Account number</dt>
				<dd>{report.accountId}</dd>
				{#if report.masterId != null}
					<dt class="label">Master number</dt>
					<dd>{report.masterId}</dd>
				{/if}
				{#if report.clientVersion}
					<dt class="label">Client version</dt>
					<dd>{report.clientVersion}</dd>
				{/if}
				{#if report.signature}
					<dt class="label">Crash signature</dt>
					<dd class="mono">{report.signature}</dd>
				{/if}
			</dl>
			{#if report.senderBanned}
				<p class="muted">This sender is banned from sending reports. Their reports are answered as received and dropped.</p>
			{:else}
				<button class="btn" disabled={busy} onclick={ban}>Ban sender from sending reports</button>
			{/if}
		</section>

		{#if report.issueUrl}
			<section class="panel rise">
				<h2>Files</h2>
				<p class="muted">The log and screenshots are in the issue this report became.</p>
				<a class="btn" href={report.issueUrl} target="_blank" rel="noopener noreferrer">Open the issue</a>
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

	.meta {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 0.4rem;
	}

	.text {
		white-space: pre-wrap;
		overflow-wrap: anywhere;
	}

	dl {
		margin: 0 0 0.8rem;
	}

	dd {
		margin: 0 0 0.5rem;
	}

	.mono {
		font-family: monospace;
		overflow-wrap: anywhere;
		font-size: 0.8rem;
	}
</style>
