<script lang="ts">
	import '@fontsource/cinzel/500.css';
	import '@fontsource/lato/400.css';
	import '@fontsource/lato/700.css';
	import '../app.css';
	import SiteNav from '#lib/components/SiteNav.svelte';
	import SiteFooter from '#lib/components/SiteFooter.svelte';

	let { children } = $props();
</script>

<SiteNav />
{@render children()}
<SiteFooter />
