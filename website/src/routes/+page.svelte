<script lang="ts">
	import hero from '#lib/assets/hero.jpg';
	import bestia from '#lib/assets/bestia.jpg';
	import build from '#lib/assets/build.jpg';
	import explore from '#lib/assets/explore.jpg';
	import PageMeta from '#lib/components/PageMeta.svelte';
	import PostCard from '#lib/components/PostCard.svelte';
	import PrivacySection from '#lib/components/PrivacySection.svelte';
	import { DOCS_URL, GITHUB_URL, SITE_ORIGIN } from '#lib/site.ts';

	let { data } = $props();

	const TITLE = 'Bestia — Open-Source Fantasy MMORPG';
	const DESCRIPTION =
		'Forge your destiny in a world reborn from chaos. Bestia is an open-source MMORPG built with Kotlin and Godot.';

	const features = [
		{
			image: bestia,
			kicker: 'Companions',
			title: 'Tame the Bestia',
			text: 'Discover, befriend and raise wild creatures warped by uncontrolled magic. Inspired by Ragnarök Online and Pokémon.'
		},
		{
			image: build,
			kicker: 'Builders',
			title: 'Rebuild Civilization',
			text: 'Reconstruct settlements from the ruins, forge alliances and shape the economy together with other survivors.'
		},
		{
			image: explore,
			kicker: 'Adventurers',
			title: 'Explore a Shattered World',
			text: 'Thousands of square kilometers of procedurally generated, magic-warped landscapes wait beyond the Rift.'
		}
	];

	const pillars = [
		['Emergent gameplay', 'The world evolves dynamically based on collective player decisions.'],
		['Faction politics', "Hasten the world's transformation — or preserve what remains."],
		['Built to scale', 'Kotlin + Spring Boot server engineered for thousands of concurrent entities.'],
		['Fully open source', 'Server and Godot client are open. Fork it, test it, extend it.']
	];
</script>

<PageMeta
	title={TITLE}
	description={DESCRIPTION}
	path="/"
	structuredData={{
		'@type': 'VideoGame',
		name: 'Bestia',
		description: DESCRIPTION,
		genre: 'MMORPG',
		gamePlatform: 'PC',
		url: SITE_ORIGIN + '/',
		sameAs: [GITHUB_URL, DOCS_URL]
	}}
/>

<section class="hero">
	<img
		src={hero}
		alt="A lone adventurer and creature overlooking a world torn by the Rift"
		width="1920"
		height="1088"
		class="backdrop"
	/>
	<div class="hero-fade"></div>
	<div class="wrap hero-text">
		<p class="eyebrow">Open-source MMORPG · In development</p>
		<h1>BESTIA</h1>
		<p class="lead">
			Forge your destiny in a world reborn from chaos. After the Rift merged realities, survivors emerge to tame,
			build and explore.
		</p>
		<div class="actions">
			<a href={GITHUB_URL} class="button primary glow">Join development</a>
			<a href="/blog/" class="button outline">Latest news</a>
		</div>
	</div>
</section>

<section id="features" class="wrap features">
	<div class="centered">
		<p class="eyebrow">Choose your path</p>
		<h2>A world torn apart</h2>
	</div>
	{#each features as feature, i (feature.title)}
		<div class="feature" class:flipped={i % 2 === 1}>
			<div class="feature-image">
				<img src={feature.image} alt={feature.title} loading="lazy" width="1280" height="832" />
			</div>
			<div>
				<p class="eyebrow kicker">{feature.kicker}</p>
				<h3>{feature.title}</h3>
				<p class="feature-text">{feature.text}</p>
			</div>
		</div>
	{/each}
</section>

<section class="pillars">
	<div class="wrap pillar-grid">
		{#each pillars as [title, text] (title)}
			<div class="pillar">
				<div class="bar"></div>
				<h4>{title}</h4>
				<p>{text}</p>
			</div>
		{/each}
	</div>
</section>

<PrivacySection />

<section class="wrap news">
	<div class="news-head">
		<h2>News from the Rift</h2>
		<a href="/blog/" class="all-posts">All posts →</a>
	</div>
	<div class="news-grid">
		{#each data.latestPosts as post (post.slug)}
			<PostCard {post} />
		{/each}
	</div>
</section>

<section class="join">
	<img src={explore} alt="" loading="lazy" width="1280" height="832" class="backdrop dim" />
	<div class="join-text">
		<h2>Join the rebellion against bad MMORPGs</h2>
		<p>Testing, bug fixes, features, documentation — every contribution shapes the world.</p>
		<div class="actions centered-actions">
			<a href={GITHUB_URL} class="button primary">GitHub</a>
			<a href={DOCS_URL} class="button outline">Read the docs</a>
		</div>
	</div>
</section>

<style>
	h2 {
		font-size: 2.25rem;
		line-height: 2.5rem;
	}

	.backdrop {
		position: absolute;
		inset: 0;
		width: 100%;
		height: 100%;
		object-fit: cover;
	}

	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: 1rem;
		margin-top: 2rem;
	}

	.glow {
		box-shadow: var(--shadow-glow);
	}

	/* Hero */

	.hero {
		position: relative;
		display: flex;
		align-items: flex-end;
		min-height: 100vh;
		overflow: hidden;
	}

	.hero-fade {
		position: absolute;
		inset: 0;
		background: linear-gradient(
			to top,
			var(--background),
			color-mix(in oklab, var(--background) 40%, transparent),
			transparent
		);
	}

	.hero-text {
		position: relative;
		padding-bottom: 6rem;
	}

	.hero-text .eyebrow {
		margin-bottom: 1rem;
	}

	h1 {
		font-size: 3.75rem;
		line-height: 1;
	}

	.lead {
		margin-top: 1.5rem;
		max-width: 36rem;
		font-size: 1.125rem;
		line-height: 1.75rem;
		color: color-mix(in oklab, var(--foreground) 85%, transparent);
	}

	/* Features */

	.features {
		display: flex;
		flex-direction: column;
		gap: 7rem;
		padding-block: 7rem;
	}

	.centered {
		text-align: center;
	}

	.centered h2 {
		margin-top: 0.75rem;
	}

	.feature {
		display: grid;
		align-items: center;
		gap: 2.5rem;
	}

	.feature-image {
		overflow: hidden;
		border: 1px solid var(--border);
		box-shadow: var(--shadow-glow);
	}

	.feature-image img {
		width: 100%;
		transition: transform 700ms;
	}

	.feature-image:hover img {
		transform: scale(1.05);
	}

	.kicker {
		color: var(--accent);
	}

	.feature h3 {
		margin-top: 0.75rem;
		font-size: 2.25rem;
		line-height: 2.5rem;
	}

	.feature-text {
		margin-top: 1rem;
		font-size: 1.125rem;
		line-height: 1.75rem;
		color: var(--muted-foreground);
	}

	/* Pillars */

	.pillars {
		border-block: 1px solid color-mix(in oklab, var(--border) 40%, transparent);
		background: color-mix(in oklab, var(--card) 40%, transparent);
	}

	.pillar-grid {
		display: grid;
		gap: 1px;
		padding-block: 5rem;
	}

	.pillar {
		padding: 1.5rem;
	}

	.bar {
		margin-bottom: 1rem;
		width: 2.5rem;
		height: 0.25rem;
		background: var(--primary);
	}

	.pillar h4 {
		font-size: 1.25rem;
		line-height: 1.75rem;
	}

	.pillar p {
		margin-top: 0.5rem;
		font-size: 0.875rem;
		line-height: 1.25rem;
		color: var(--muted-foreground);
	}

	/* News */

	.news {
		padding-block: 7rem;
	}

	.news-head {
		display: flex;
		align-items: flex-end;
		justify-content: space-between;
		margin-bottom: 2.5rem;
	}

	.all-posts {
		font-size: 0.875rem;
		line-height: 1.25rem;
		text-transform: uppercase;
		letter-spacing: 0.1em;
		color: var(--primary);
	}

	.news-grid {
		display: grid;
		gap: 1.5rem;
	}

	/* Join */

	.join {
		position: relative;
		overflow: hidden;
		padding-block: 7rem;
		text-align: center;
	}

	.dim {
		opacity: 0.25;
	}

	.join-text {
		position: relative;
		max-width: 42rem;
		margin-inline: auto;
		padding-inline: 1.5rem;
	}

	.join-text p {
		margin-top: 1rem;
		color: var(--muted-foreground);
	}

	.centered-actions {
		justify-content: center;
	}

	@media (min-width: 40rem) {
		h1 {
			font-size: 6rem;
		}

		.centered h2,
		.join h2 {
			font-size: 3rem;
			line-height: 1;
		}

		.pillar-grid {
			grid-template-columns: repeat(2, 1fr);
		}
	}

	@media (min-width: 48rem) {
		h1 {
			font-size: 8rem;
		}

		.feature {
			grid-template-columns: 1fr 1fr;
		}

		.feature.flipped > :first-child {
			order: 2;
		}

		.news-grid {
			grid-template-columns: repeat(3, 1fr);
		}
	}

	@media (min-width: 64rem) {
		.pillar-grid {
			grid-template-columns: repeat(4, 1fr);
		}
	}
</style>
