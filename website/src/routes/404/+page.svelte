<svelte:head>
	<title>Page not found — Bestia</title>
	<meta name="robots" content="noindex" />
</svelte:head>

<main>
	<h1>404</h1>
	<h2>Page not found</h2>
	<p>The page you're looking for doesn't exist or has been moved.</p>
	<a href="/" class="button primary">Go home</a>
</main>

<style>
	main {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		min-height: 100vh;
		padding-inline: 1rem;
		text-align: center;
	}

	h1 {
		font-size: 4.5rem;
		line-height: 1;
	}

	h2 {
		margin-top: 1rem;
		font-size: 1.25rem;
		line-height: 1.75rem;
	}

	p {
		margin: 0.5rem 0 1.5rem;
		font-size: 0.875rem;
		color: var(--muted-foreground);
	}
</style>
