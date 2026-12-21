<script lang="ts">
	import { page } from '$app/state';
	import { live } from '#lib/live.svelte.ts';
	import Icon from './Icon.svelte';

	/** Without a Master every tab is locked: each one shows a Master's own things. */
	let { masterId }: { masterId: number | null } = $props();

	/** [pages] are reached through their tab's own page on a phone, and listed under it where the rail has room. */
	const tabs = $derived([
		{ path: '', label: 'Master', icon: 'chart-bar', pages: [{ path: '/survey', label: 'Theodolites' }] },
		{
			path: '/bestia',
			label: 'Bestia',
			icon: 'shield',
			pages: [
				{ path: '/workshop', label: 'Workshop' },
				{ path: '/diary', label: 'Diary' }
			]
		},
		{ path: '/bag', label: 'Bag', icon: 'backpack', pages: [] },
		{ path: '/map', label: 'Map', icon: 'map-pin', pages: [] },
		{ path: '/compendium', label: 'Book', icon: 'book', pages: [] },
		{ path: '/chat', label: 'Chat', icon: 'message-circle', pages: [] },
		{
			path: '/mail',
			label: 'Mail',
			icon: 'mail',
			pages: [
				{ path: '/board', label: 'Commissions' },
				{ path: '/auction', label: 'Auction' }
			]
		}
	]);

	const here = $derived(page.url.pathname);
	const hrefOf = (path: string) => `/m/${masterId}${path}`;
	const current = (path: string) => (here === hrefOf(path) ? 'page' : undefined);
</script>

<nav class="tabbar" aria-label="Main">
	<span class="brand">Bestia</span>
	{#each tabs as tab (tab.label)}
		{#if masterId === null}
			<span class="tab locked" aria-disabled="true">
				<Icon name={tab.icon} size={22} />
				<span>{tab.label}</span>
			</span>
		{:else}
			{@const within = [tab, ...tab.pages].some((it) => current(it.path))}
			<a href={hrefOf(tab.path)} class="tab" class:active={within} aria-current={current(tab.path)}>
				<Icon name={tab.icon} size={22} />
				<span>{tab.label}</span>
			</a>
			{#each tab.pages as sub (sub.path)}
				<a href={hrefOf(sub.path)} class="sub" class:active={current(sub.path)} aria-current={current(sub.path)}>{sub.label}</a>
			{/each}
		{/if}
	{/each}

	<div class="foot">
		<span class="chip" class:live={live.connected}>{live.connected ? 'listening' : 'offline'}</span>
		<a href="/masters" class="sub"><Icon name="users" size={18} /> Masters</a>
		<a href="/settings" class="sub"><Icon name="settings" size={18} /> Settings</a>
	</div>
</nav>

<style>
	nav {
		position: fixed;
		inset: auto 0 0 0;
		z-index: 1000;
		display: grid;
		grid-template-columns: repeat(7, 1fr);
		height: calc(var(--nav-height) + env(safe-area-inset-bottom));
		padding-bottom: env(safe-area-inset-bottom);
		border-top: 1px solid var(--edge);
		background: linear-gradient(180deg, #1d1814, #15120f);
		box-shadow: 0 -6px 18px rgb(0 0 0 / 45%);
	}

	.tab {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 0.2rem;
		font-family: var(--label);
		font-weight: 600;
		font-size: 0.7rem;
		letter-spacing: 0.06em;
		text-transform: uppercase;
		color: var(--muted);
	}

	.tab.active {
		color: var(--brass);
	}

	.tab.locked {
		opacity: 0.35;
	}

	.brand,
	.sub,
	.foot {
		display: none;
	}

	@media (min-width: 48rem) {
		:global(body:has(nav.tabbar)) {
			padding-left: var(--rail-width);
		}

		nav {
			inset: 0 auto 0 0;
			display: flex;
			flex-direction: column;
			gap: 0.25rem;
			width: var(--rail-width);
			height: auto;
			padding: calc(env(safe-area-inset-top) + 0.75rem) 0.5rem 0.75rem calc(env(safe-area-inset-left) + 0.5rem);
			overflow-y: auto;
			border-top: 0;
			border-right: 1px solid var(--edge);
			box-shadow: none;
		}

		.tab {
			flex: none;
			min-height: 3.5rem;
			border-radius: 0.5rem;
		}

		.tab.active {
			background: var(--card-hi);
		}
	}

	@media (min-width: 64rem) {
		nav {
			gap: 0.1rem;
			padding-inline: calc(env(safe-area-inset-left) + 0.75rem) 0.75rem;
		}

		.brand {
			display: block;
			padding: 0.25rem 0.6rem 0.9rem;
			font-family: var(--display);
			font-size: 1.25rem;
			font-weight: 700;
			letter-spacing: 0.2em;
			text-transform: uppercase;
			color: var(--brass);
		}

		.tab {
			flex-direction: row;
			justify-content: flex-start;
			gap: 0.75rem;
			min-height: 2.6rem;
			padding: 0 0.6rem;
			font-size: 0.9rem;
			letter-spacing: 0.02em;
			text-transform: none;
		}

		.sub {
			display: flex;
			align-items: center;
			gap: 0.6rem;
			min-height: 2rem;
			padding: 0 0.6rem 0 3.4rem;
			border-radius: 0.5rem;
			font-family: var(--label);
			font-weight: 600;
			font-size: 0.8rem;
			color: var(--muted);
		}

		.sub.active {
			color: var(--brass);
		}

		.foot {
			display: grid;
			justify-items: start;
			gap: 0.1rem;
			margin-top: auto;
			padding-top: 0.75rem;
		}

		.foot .chip {
			margin: 0 0 0.4rem 0.6rem;
		}

		.foot .sub {
			padding-left: 0.6rem;
		}
	}

	@media (hover: hover) {
		a:hover {
			color: var(--ink);
		}
	}
</style>
