<script lang="ts">
	import { page } from '$app/state';
	import { DOCS_URL, GITHUB_URL } from '#lib/site.ts';

	const onBlog = $derived(page.url.pathname.startsWith('/blog'));
</script>

<header>
	<nav class="wrap">
		<a href="/" class="logo">BESTIA</a>
		<div class="links">
			<a href="/#features" class="wide-only">Features</a>
			<a href="/blog/" class:current={onBlog}>Blog</a>
			<a href={DOCS_URL} class="wide-only">Docs</a>
			<a href={GITHUB_URL} class="github">GitHub</a>
		</div>
	</nav>
</header>

<style>
	header {
		position: fixed;
		inset-inline: 0;
		top: 0;
		z-index: 50;
		border-bottom: 1px solid color-mix(in oklab, var(--border) 40%, transparent);
		background: color-mix(in oklab, var(--background) 70%, transparent);
		backdrop-filter: blur(8px);
	}

	nav {
		display: flex;
		align-items: center;
		justify-content: space-between;
		padding-block: 1rem;
	}

	.logo {
		font-family: var(--font-display);
		font-size: 1.5rem;
		line-height: 2rem;
		letter-spacing: 0.3em;
	}

	.links {
		display: flex;
		align-items: center;
		gap: 1.5rem;
		font-size: 0.875rem;
		line-height: 1.25rem;
		text-transform: uppercase;
		letter-spacing: 0.1em;
		color: var(--muted-foreground);
	}

	.links a:hover,
	.current {
		color: var(--primary);
	}

	.wide-only {
		display: none;
	}

	@media (min-width: 40rem) {
		.wide-only {
			display: inline;
		}
	}

	.links .github {
		background: var(--primary);
		color: var(--primary-foreground);
		padding: 0.5rem 1rem;
		font-weight: 700;
	}

	.links .github:hover {
		background: color-mix(in oklab, var(--primary) 90%, transparent);
		color: var(--primary-foreground);
	}
</style>
