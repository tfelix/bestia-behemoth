<script lang="ts">
	import { DEFAULT_SHARE_IMAGE, SITE_ORIGIN } from '#lib/site.ts';

	let {
		title,
		description,
		path,
		type = 'website',
		image = DEFAULT_SHARE_IMAGE,
		structuredData
	}: {
		title: string;
		description: string;
		path: string;
		type?: 'website' | 'article';
		image?: string;
		structuredData?: Record<string, unknown>;
	} = $props();

	const url = $derived(SITE_ORIGIN + path);
	const imageUrl = $derived(SITE_ORIGIN + image);
	// Svelte does not render a <script> tag inside markup, so the JSON-LD block is written as raw html.
	const jsonLd = $derived(
		structuredData
			? `<script type="application/ld+json">${JSON.stringify({ '@context': 'https://schema.org', ...structuredData }).replaceAll('<', '\\u003c')}</` + 'script>'
			: ''
	);
</script>

<svelte:head>
	<title>{title}</title>
	<meta name="description" content={description} />
	<link rel="canonical" href={url} />
	<meta property="og:title" content={title} />
	<meta property="og:description" content={description} />
	<meta property="og:type" content={type} />
	<meta property="og:url" content={url} />
	<meta property="og:image" content={imageUrl} />
	<meta name="twitter:card" content="summary_large_image" />
	<meta name="twitter:image" content={imageUrl} />
	{@html jsonLd}
</svelte:head>
