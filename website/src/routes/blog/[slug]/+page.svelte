<script lang="ts">
	import PageMeta from '#lib/components/PageMeta.svelte';
	import { DEFAULT_SHARE_IMAGE, SITE_ORIGIN } from '#lib/site.ts';

	let { data } = $props();
	const post = $derived(data.post);
	const path = $derived(`/blog/${post.slug}/`);
	const image = $derived(post.cover ?? DEFAULT_SHARE_IMAGE);
</script>

<PageMeta
	title="{post.title} — Bestia Blog"
	description={post.excerpt}
	{path}
	type="article"
	{image}
	structuredData={{
		'@type': 'BlogPosting',
		headline: post.title,
		description: post.excerpt,
		datePublished: post.date,
		image: SITE_ORIGIN + image,
		url: SITE_ORIGIN + path
	}}
/>
<svelte:head>
	<meta property="article:published_time" content={post.date} />
</svelte:head>

<article>
	<a href="/blog/" class="back">← All posts</a>
	<p class="meta">{post.tag} · {post.date}</p>
	<h1>{post.title}</h1>
	<!-- Our own markdown, rendered at build time. -->
	<div class="prose">{@html post.html}</div>
</article>

<style>
	article {
		max-width: 42rem;
		margin-inline: auto;
		padding: 9rem 1.5rem 6rem;
	}

	.back {
		font-size: 0.875rem;
		line-height: 1.25rem;
		text-transform: uppercase;
		letter-spacing: 0.1em;
		color: var(--primary);
	}

	.meta {
		margin-top: 2rem;
		font-size: 0.75rem;
		line-height: 1rem;
		text-transform: uppercase;
		letter-spacing: 0.1em;
		color: var(--accent);
	}

	h1 {
		margin-top: 0.75rem;
		font-size: 2.25rem;
		line-height: 2.5rem;
	}

	@media (min-width: 40rem) {
		h1 {
			font-size: 3rem;
			line-height: 1;
		}
	}

	.prose {
		margin-top: 2.5rem;
		font-size: 1.125rem;
		line-height: 1.75;
		color: color-mix(in oklab, var(--foreground) 85%, transparent);
	}

	.prose > :global(* + *) {
		margin-top: 1.25rem;
	}

	.prose :global(:is(h1, h2, h3)) {
		margin-top: 2.5rem;
		color: var(--foreground);
	}

	.prose :global(h1) {
		font-size: 2rem;
	}

	.prose :global(h2) {
		font-size: 1.6rem;
	}

	.prose :global(h3) {
		font-size: 1.3rem;
	}

	.prose :global(a) {
		color: var(--primary);
		text-decoration: underline;
	}

	.prose :global(ul) {
		list-style: disc;
		padding-left: 1.5rem;
	}

	.prose :global(ol) {
		list-style: decimal;
		padding-left: 1.5rem;
	}

	.prose :global(code) {
		background: var(--muted);
		padding: 0.1rem 0.35rem;
		border-radius: 0.2rem;
		font-size: 0.9em;
	}

	.prose :global(pre) {
		background: var(--card);
		padding: 1rem;
		overflow-x: auto;
		border-radius: var(--radius);
	}

	.prose :global(blockquote) {
		border-left: 3px solid var(--accent);
		padding-left: 1rem;
		font-style: italic;
	}

	.prose :global(img) {
		border-radius: var(--radius);
	}
</style>
