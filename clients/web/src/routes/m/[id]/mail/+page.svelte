<script lang="ts">
	import { page } from '$app/state';
	import { age } from '#lib/age.ts';
	import { ApiError, getJson, sendJson } from '#lib/api/client.ts';
	import type { CollectOrder, Letter, LetterOrder, Mailbox, SendOrder } from '#lib/api/model.ts';
	import { shown } from '#lib/chatFilter.svelte.ts';
	import Detail from '#lib/components/Detail.svelte';
	import ItemIcon from '#lib/components/ItemIcon.svelte';
	import { guarded } from '#lib/guard.ts';
	import { live } from '#lib/live.svelte.ts';
	import { keptFor, letterRefusal, MAX_BODY_LENGTH, MAX_SUBJECT_LENGTH, parcelRefusal, POSTAGE, replySubject } from '#lib/mail.ts';
	import { itemName } from '#lib/names.ts';
	import { wide } from '#lib/wide.ts';

	const masterId = $derived(Number(page.params.id));

	let letters = $state<Letter[] | null>(null);
	let mailbox = $state<Mailbox | null>(null);
	// The bestia that stands at a post office for the master. Without one the app can only watch parcels come.
	let actor = $state<number | null>(null);
	let posting = $state(false);
	let parcelTo = $state('');
	let gold = $state(0);
	let cod = $state(0);
	let coachOnly = $state(false);
	let packed = $state<Record<number, number>>({});
	let parcelKey = crypto.randomUUID();
	let parcelNote = $state<string | null>(null);
	let failure = $state<string | null>(null);
	let openId = $state<number | null>(null);
	let now = $state(Date.now());
	const opened = $derived(letters?.find((it) => it.letterId === openId) ?? null);

	let writing = $state(false);
	let recipient = $state('');
	let subject = $state('');
	let body = $state('');
	// Kept until the letter is surely sent or surely refused, so sending again after a timeout cannot pay twice.
	let key = crypto.randomUUID();
	let sending = $state(false);
	let note = $state<string | null>(null);

	const path = $derived(`/v1/web-client/masters/${masterId}/letters`);

	async function load(id: number) {
		try {
			const asBestia = actor === null ? '' : `?bestiaId=${actor}`;
			const [box, waiting] = await guarded(() =>
				Promise.all([getJson<Letter[]>(`/v1/web-client/masters/${id}/letters`), getJson<Mailbox>(`/v1/web-client/masters/${id}/parcels${asBestia}`)])
			);
			if (id === masterId) {
				letters = box;
				mailbox = waiting;
			}
			failure = null;
		} catch (e) {
			failure = String((e as Error).message);
		}
	}

	$effect(() => {
		const id = masterId;
		letters = null;
		void load(id);
		return live.on((event) => (event.type === 'LetterArrived' || event.type === 'ParcelArrived') && event.data.masterId === id && void load(id));
	});

	$effect(() => {
		const timer = setInterval(() => (now = Date.now()), 60_000);
		return () => clearInterval(timer);
	});

	async function act(action: () => Promise<void>) {
		parcelNote = null;
		try {
			await guarded(action);
		} catch (e) {
			parcelNote = (e instanceof ApiError && parcelRefusal(e.status)) || String((e as Error).message);
		}
		await load(masterId);
	}

	function take(parcelId: number, slotIds: number[] = []) {
		if (actor === null) return;
		const order: CollectOrder = { playerBestiaId: actor, slotIds };
		void act(() => sendJson<void>('POST', `/v1/web-client/masters/${masterId}/parcels/${parcelId}/collect`, order));
	}

	function sendParcel(e: SubmitEvent) {
		e.preventDefault();
		if (actor === null) return;
		const order: SendOrder = {
			playerBestiaId: actor,
			recipientName: parcelTo.trim(),
			items: Object.entries(packed)
				.filter(([, amount]) => amount > 0)
				.map(([playerItemId, amount]) => ({ playerItemId: Number(playerItemId), amount })),
			gold,
			codPrice: cod,
			coachOnly
		};
		void act(async () => {
			await sendJson<void>('POST', `/v1/web-client/masters/${masterId}/parcels/send`, order, { 'Idempotency-Key': parcelKey });
			parcelKey = crypto.randomUUID();
			posting = false;
			packed = {};
			gold = 0;
			cod = 0;
			parcelNote = `Sent to ${order.recipientName}.`;
		});
	}

	function open(letter: Letter) {
		openId = openId === letter.letterId ? null : letter.letterId;
		if (letter.read) return;

		letter.read = true;
		void guarded(() => sendJson<void>('PUT', `${path}/${letter.letterId}/read`, {})).catch(() => {
			// Read again next time: the mark is only a convenience.
		});
	}

	async function throwAway(letter: Letter) {
		try {
			await guarded(() => sendJson<void>('DELETE', `${path}/${letter.letterId}`, undefined));
			letters = letters?.filter((it) => it.letterId !== letter.letterId) ?? null;
		} catch (e) {
			failure = String((e as Error).message);
		}
	}

	function write(to: string = '', about: string = '') {
		recipient = to;
		subject = about;
		body = '';
		note = null;
		writing = true;
	}

	async function send(e: SubmitEvent) {
		e.preventDefault();
		if (sending) return;

		sending = true;
		note = null;
		try {
			const order: LetterOrder = { recipientName: recipient.trim(), subject: subject.trim(), body: body.trim() };
			await guarded(() => sendJson<void>('POST', path, order, { 'Idempotency-Key': key }));
			key = crypto.randomUUID();
			writing = false;
			note = `The pigeon flies off to ${order.recipientName}.`;
		} catch (e) {
			if (e instanceof ApiError && e.status === 504) {
				note = 'No answer yet - send again to make sure.';
			} else {
				key = crypto.randomUUID();
				note = (e instanceof ApiError && letterRefusal(e.status)) || String((e as Error).message);
			}
		} finally {
			sending = false;
		}
	}
</script>

{#snippet letterText(letter: Letter)}
	<p class="body">{shown(letter.body)}</p>
	<div class="actions">
		<span class="muted small">Kept for {keptFor(letter.expiresAtEpochMs, now)}</span>
		<button class="btn" onclick={() => throwAway(letter)}>Throw away</button>
		<button class="btn" onclick={() => write(letter.senderName, replySubject(letter.subject))}>Reply</button>
	</div>
{/snippet}

<main class="page wide">
	<div class="split">
		<div>
			<div class="head">
				<h1 class="title">Letters</h1>
				<a class="btn in-rail" href={`/m/${masterId}/board`}>Commissions</a>
				<a class="btn in-rail" href={`/m/${masterId}/auction`}>Auction</a>
				{#if !writing}<button class="btn" onclick={() => write()}>Write</button>{/if}
			</div>

			{#if writing}
				<form class="panel composer" onsubmit={send}>
					<input bind:value={recipient} placeholder="To (a master's name)" aria-label="To" autocomplete="off" />
					<input bind:value={subject} maxlength={MAX_SUBJECT_LENGTH} placeholder="Subject" aria-label="Subject" />
					<textarea bind:value={body} maxlength={MAX_BODY_LENGTH} rows="6" aria-label="Letter"></textarea>
					<div class="actions">
						<button type="button" class="btn" onclick={() => (writing = false)}>Cancel</button>
						<button class="btn primary" disabled={sending || !recipient.trim() || (!subject.trim() && !body.trim())}>
							{sending ? 'Sending…' : `Send (${POSTAGE} gold)`}
						</button>
					</div>
				</form>
			{/if}
			{#if note}<p class="muted small">{note}</p>{/if}

			{#if (mailbox?.workers.length ?? 0) > 0}
				<label class="actor">
					Act as
					<select bind:value={actor} onchange={() => void load(masterId)} aria-label="Act as">
						<option value={null}>Nobody, just watch</option>
						{#each mailbox?.workers ?? [] as worker (worker.playerBestiaId)}
							<option value={worker.playerBestiaId}>{worker.name}, at the post office of {worker.officeName}</option>
						{/each}
					</select>
				</label>
				<p class="muted small">Your Bestia takes and sends from its own bag. Your own bag is not there.</p>
			{/if}
			{#if actor !== null}
				{#if !posting}<button class="btn" onclick={() => (posting = true)}>Send a parcel</button>{/if}
				{#if posting}
					<form class="panel composer" onsubmit={sendParcel}>
						<input bind:value={parcelTo} placeholder="To (a master's name)" aria-label="Parcel to" autocomplete="off" />
						{#each mailbox?.bag ?? [] as line (line.playerItemId)}
							<label class="small">
								<span class="good"><ItemIcon item={line.item} size={24} /> {itemName(line.item)} (has {line.amount})</span>
								<input type="number" min="0" max={line.amount} bind:value={packed[line.playerItemId]} aria-label={itemName(line.item)} />
							</label>
						{/each}
						<label class="small">Gold, as a post note (1.5% fee) <input type="number" min="0" bind:value={gold} /></label>
						<label class="small">Cash on delivery <input type="number" min="0" bind:value={cod} /></label>
						<label class="small"><input type="checkbox" bind:checked={coachOnly} /> Coach only</label>
						<div class="actions">
							<button type="button" class="btn" onclick={() => (posting = false)}>Cancel</button>
							<button class="btn primary" disabled={!parcelTo.trim()}>Send</button>
						</div>
					</form>
				{/if}
			{/if}
			{#if parcelNote}<p class="muted small">{parcelNote}</p>{/if}

			{#if (mailbox?.parcels.length ?? 0) > 0}
				<section class="panel">
					<h2 class="label">Parcels</h2>
					{#each mailbox?.parcels ?? [] as parcel (parcel.parcelId)}
						<article class="parcel">
							<strong>{parcel.returning ? `Returned from ${parcel.senderName}` : `From ${parcel.senderName}`}</strong>
							<span class="goods muted small">
								{#each parcel.goods as g (g.slotId)}
									{#if parcel.collectable}
										<button class="btn small" onclick={() => take(parcel.parcelId, [g.slotId])}><ItemIcon item={g.item} size={24} /> {g.amount} × {itemName(g.item)}</button>
									{:else}
										<span class="good"><ItemIcon item={g.item} size={24} /> {g.amount} × {itemName(g.item)}</span>
									{/if}
								{/each}
							</span>
							{#if parcel.collectable}
								<button class="btn" onclick={() => take(parcel.parcelId)}>
									{parcel.codDue > 0 ? `Pay ${parcel.codDue} gold and take all` : 'Take all'}
								</button>
							{/if}
							<span class="muted small">
								{parcel.arrived
									? `Waits at ${parcel.destinationName}`
									: `On the road to ${parcel.destinationName}, arrives by ${new Date(parcel.latestArrivalEpochMs).toLocaleString()}`}
							</span>
						</article>
					{/each}
				</section>
			{/if}

			{#if failure}
				<p class="muted">{failure}</p>
			{:else if letters === null}
				<p class="muted">Looking in the mailbox…</p>
			{:else if letters.length === 0}
				<p class="muted">No letters. A pigeon brings them to you, wherever you are.</p>
			{:else}
				<section class="panel">
					{#each letters as letter (letter.letterId)}
						<article class="letter" class:unread={!letter.read} class:open={openId === letter.letterId}>
							<button class="summary" onclick={() => open(letter)} aria-expanded={openId === letter.letterId}>
								<strong>{shown(letter.subject) || '(no subject)'}</strong>
								<span class="muted small">{letter.senderName} · {age(letter.sentAtEpochMs, now)}</span>
							</button>
							{#if openId === letter.letterId && !wide.current}{@render letterText(letter)}{/if}
						</article>
					{/each}
				</section>
			{/if}
		</div>
		{#if wide.current}
			<Detail open={opened !== null} hint="Pick a letter to read it." label="Letter" onclose={() => (openId = null)}>
				{#if opened}
					<h2>{shown(opened.subject) || '(no subject)'}</h2>
					<p class="muted small">{opened.senderName} · {age(opened.sentAtEpochMs, now)}</p>
					{@render letterText(opened)}
				{/if}
			</Detail>
		{/if}
	</div>
</main>

<style>
	.head {
		display: flex;
		flex-wrap: wrap;
		gap: 0.4rem;
		align-items: center;
		margin-bottom: 0.8rem;
	}

	.title {
		margin: 0;
	}

	.actor {
		display: flex;
		gap: 0.5rem;
		align-items: center;
	}

	.composer {
		display: grid;
		gap: 0.5rem;
	}

	.composer input,
	.composer textarea {
		min-height: 2.75rem;
		padding: 0.5rem 0.75rem;
		border: 1px solid var(--edge);
		border-radius: 0.5rem;
		background: #171310;
		color: var(--ink);
		font: inherit;
	}

	.actions {
		display: flex;
		align-items: center;
		justify-content: flex-end;
		gap: 0.5rem;
	}

	.actions .muted {
		margin-right: auto;
	}

	.parcel {
		display: grid;
		padding: 0.4rem 0;
	}

	.parcel + .parcel {
		border-top: 1px solid var(--edge);
	}

	.letter + .letter {
		border-top: 1px solid var(--edge);
	}

	.summary {
		display: grid;
		width: 100%;
		padding: 0.6rem 0;
		border: 0;
		background: none;
		color: var(--ink);
		font: inherit;
		text-align: left;
		cursor: pointer;
	}

	/* On a row of its own on a phone, so the three buttons share the next one. */
	.head .title {
		flex: 1 0 100%;
	}

	.goods {
		display: flex;
		flex-wrap: wrap;
		gap: 0.4rem 0.8rem;
		margin: 0.3rem 0;
	}

	.good {
		display: inline-flex;
		align-items: center;
		gap: 0.35rem;
	}

	.unread strong {
		color: var(--brass);
	}

	.body {
		margin: 0 0 0.6rem;
		white-space: pre-wrap;
		overflow-wrap: anywhere;
		line-height: 1.45;
	}

	.small {
		font-size: 0.85rem;
	}

	@media (min-width: 48rem) {
		.head .title {
			flex: 1;
		}
	}

	@media (min-width: 64rem) {
		.split {
			grid-template-columns: minmax(0, 1fr) minmax(24rem, 1fr);
		}

		.letter.open {
			box-shadow: inset 3px 0 0 var(--brass);
		}

		.letter.open .summary {
			padding-left: 0.75rem;
		}
	}
</style>
