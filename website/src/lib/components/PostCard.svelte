<script lang="ts">
	import type { PostSummary } from '#lib/post.ts';

	let { post, large = false }: { post: PostSummary; large?: boolean } = $props();
</script>

<a href="/blog/{post.slug}/" class="card" class:large>
	<span class="meta">{post.tag} · {post.date}</span>
	<h3>{post.title}</h3>
	<p>{post.excerpt}</p>
</a>

<style>
	.card {
		display: block;
		border: 1px solid var(--border);
		background: var(--card);
		padding: 1.5rem;
		transition:
			transform 150ms,
			border-color 150ms;
	}

	.card:hover {
		transform: translateY(-0.25rem);
		border-color: var(--primary);
	}

	.meta {
		font-size: 0.75rem;
		line-height: 1rem;
		text-transform: uppercase;
		letter-spacing: 0.1em;
		color: var(--accent);
	}

	h3 {
		margin-top: 0.75rem;
		font-size: 1.25rem;
		line-height: 1.75rem;
	}

	p {
		margin-top: 0.75rem;
		font-size: 0.875rem;
		line-height: 1.25rem;
		color: var(--muted-foreground);
	}

	/* The blog index lists posts one under the other, with more room for each. */
	.large {
		padding: 2rem;
	}

	.large:hover {
		transform: none;
	}

	.large h3 {
		margin-top: 0.5rem;
		font-size: 1.5rem;
		line-height: 2rem;
	}

	.large p {
		margin-top: 0.5rem;
		font-size: 1rem;
		line-height: 1.5rem;
	}
</style>
