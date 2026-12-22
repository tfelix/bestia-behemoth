<script lang="ts">
	import { page } from '$app/state';
	import type { Recap } from '#lib/api/model.ts';
	import { guarded } from '#lib/guard.ts';
	import { recapOf, scenes, type Scene } from '#lib/recap.ts';

	const masterId = $derived(Number(page.params.id));

	let recap = $state<Recap | null>(null);
	let told = $state<Scene[]>([]);
	let at = $state(0);
	let paused = $state(false);
	let failure = $state<string | null>(null);

	const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
	const scene = $derived(told[at]);
	const isLast = $derived(at >= told.length - 1);

	/** Long enough to read it once the last word has appeared. */
	const readingMs = $derived(scene ? 2600 + scene.text.split(' ').length * 260 : 0);

	const embers = Array.from({ length: 26 }, (_, i) => ({
		left: (i * 37) % 100,
		size: 2 + ((i * 7) % 4),
		seconds: 9 + ((i * 5) % 11),
		delay: -((i * 13) % 20)
	}));

	async function load(id: number) {
		try {
			recap = await guarded(() => recapOf(id));
			tellAnew();
		} catch (e) {
			failure = e instanceof Error ? e.message : String(e);
		}
	}

	function tellAnew() {
		if (!recap?.worldName) return;
		told = scenes(recap);
		at = 0;
		paused = still;
	}

	function turn(by: number) {
		at = Math.min(told.length - 1, Math.max(0, at + by));
	}

	function onkeydown(event: KeyboardEvent) {
		if (event.key === 'ArrowRight') turn(1);
		else if (event.key === 'ArrowLeft') turn(-1);
		else if (event.key === ' ' && !(event.target instanceof HTMLButtonElement)) paused = !paused;
		else return;
		event.preventDefault();
	}

	$effect(() => void load(masterId));

	$effect(() => {
		if (!scene || paused || isLast) return;
		const timer = setTimeout(() => turn(1), readingMs);
		return () => clearTimeout(timer);
	});
</script>

<svelte:window {onkeydown} />

<main class="stage">
	<div class="sky" aria-hidden="true">
		{#each embers as ember, i (i)}
			<span
				style:left="{ember.left}%"
				style:width="{ember.size}px"
				style:height="{ember.size}px"
				style:animation-duration="{ember.seconds}s"
				style:animation-delay="{ember.delay}s"
			></span>
		{/each}
	</div>

	<header>
		<a href={`/m/${masterId}`} class="back">‹ Back</a>
		{#if told.length > 0}
			<div class="steps" aria-hidden="true">
				{#each told as _, i (i)}
					<i
						class:done={i < at}
						class:now={i === at}
						class:waiting={paused || isLast}
						style:--reading="{readingMs}ms"
					></i>
				{/each}
			</div>
		{/if}
	</header>

	{#if failure}
		<p class="alert">{failure}</p>
	{:else if recap === null}
		<p class="muted quiet">The bards are tuning their strings…</p>
	{:else if !recap.worldName}
		<p class="muted quiet">No world has ended yet. When this one does, its tales will be told here.</p>
	{:else if scene}
		<button class="turn before" aria-label="The tale before" disabled={at === 0} onclick={() => turn(-1)}></button>
		<button class="turn after" aria-label="The next tale" disabled={isLast} onclick={() => turn(1)}></button>

		{#key scene}
			<article class={scene.kind} aria-live="polite">
				{#if scene.kind === 'title' && scene.note}<span class="label">{scene.note}</span>{/if}
				<p class="line">
					{#each scene.text.split(' ') as word, i (i)}<span class="word" style:--turn={i}>{word}</span>{' '}{/each}
				</p>
				{#if scene.kind === 'end' && scene.note}<p class="muted">{scene.note}</p>{/if}
				<span class="rule" aria-hidden="true"></span>
			</article>
		{/key}

		<footer>
			{#if isLast}
				<button class="btn primary" onclick={tellAnew}>Tell me other tales</button>
			{:else}
				<button class="btn" onclick={() => (paused = !paused)}>{paused ? 'Go on by itself' : 'Wait here'}</button>
			{/if}
		</footer>
	{/if}
</main>

<style>
	/* Beside the rail, but over the tab bar of a phone: there nothing but the tale is on screen. */
	.stage {
		position: fixed;
		inset: 0 0 0 var(--rail-width);
		z-index: 1100;
		display: grid;
		grid-template-rows: auto 1fr auto;
		padding: calc(env(safe-area-inset-top) + 1rem) var(--gutter) calc(env(safe-area-inset-bottom) + 1.5rem);
		overflow: hidden;
		background:
			radial-gradient(90% 55% at 50% 108%, rgb(194 112 58 / 45%), transparent 70%),
			radial-gradient(70% 50% at 50% 0%, #2a2440 0%, transparent 75%),
			#0d0b10;
	}

	header {
		position: relative;
		z-index: 2;
		display: grid;
		gap: 0.75rem;
	}

	.back {
		justify-self: start;
		font-family: var(--label);
		font-weight: 600;
		color: var(--muted);
	}

	.steps {
		display: flex;
		gap: 0.25rem;
	}

	.steps i {
		position: relative;
		flex: 1;
		height: 3px;
		border-radius: 2px;
		background: rgb(255 255 255 / 14%);
		overflow: hidden;
	}

	.steps i.done {
		background: var(--brass);
	}

	.steps i.now::after {
		content: '';
		position: absolute;
		inset: 0;
		background: var(--brass);
		transform-origin: left;
		animation: fill var(--reading) linear both;
	}

	.steps i.now.waiting::after {
		animation: none;
	}

	.quiet {
		align-self: center;
		margin: 0 auto;
		max-width: 28rem;
		text-align: center;
	}

	article {
		align-self: center;
		display: grid;
		justify-items: center;
		gap: 1.1rem;
		max-width: 38rem;
		margin: 0 auto;
		text-align: center;
		pointer-events: none;
	}

	.line {
		margin: 0;
		font-family: var(--display);
		font-size: clamp(1.25rem, 1rem + 2vw, 2rem);
		line-height: 1.5;
		text-wrap: balance;
		text-shadow: 0 0 24px rgb(201 164 92 / 35%);
	}

	.title .line,
	.end .line {
		font-size: clamp(2rem, 1.4rem + 4vw, 3.6rem);
		line-height: 1.2;
		color: var(--brass);
	}

	.own .line {
		color: #ffdcb8;
	}

	.word {
		display: inline-block;
		animation: appear 900ms cubic-bezier(0.2, 0.7, 0.2, 1) both;
		animation-delay: calc(var(--turn) * 110ms);
	}

	.rule {
		width: min(12rem, 50vw);
		height: 1px;
		background: linear-gradient(90deg, transparent, var(--brass), transparent);
		animation: draw 1400ms ease-out 300ms both;
	}

	/* The halves of the screen turn the page, as in the stories people know from their phones. */
	.turn {
		position: absolute;
		inset-block: 5rem 6rem;
		z-index: 1;
		width: 50%;
		border: 0;
		background: none;
		cursor: pointer;
	}

	.turn:disabled {
		cursor: default;
	}

	.before {
		left: 0;
	}

	.after {
		right: 0;
	}

	footer {
		position: relative;
		z-index: 2;
		justify-self: center;
	}

	.sky {
		position: absolute;
		inset: 0;
	}

	.sky span {
		position: absolute;
		bottom: -1rem;
		border-radius: 50%;
		background: #f0a860;
		box-shadow: 0 0 8px 2px rgb(240 150 70 / 55%);
		opacity: 0;
		animation: drift linear infinite;
	}

	@keyframes appear {
		from {
			opacity: 0;
			filter: blur(10px);
			transform: translateY(0.6em);
		}
	}

	@keyframes draw {
		from {
			transform: scaleX(0);
		}
	}

	@keyframes fill {
		from {
			transform: scaleX(0);
		}
	}

	@keyframes drift {
		10% {
			opacity: 0.9;
		}
		60% {
			opacity: 0.5;
		}
		100% {
			opacity: 0;
			transform: translate(3rem, -85vh);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.word,
		.rule,
		.steps i.now::after,
		.sky span {
			animation: none;
		}
	}
</style>
