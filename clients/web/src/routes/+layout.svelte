<script lang="ts">
	import '@fontsource/cinzel/600.css';
	import '@fontsource/cinzel/700.css';
	import '../app.css';
	import { onMount } from 'svelte';
	import Toasts from '#lib/components/Toasts.svelte';
	import { followSignOut } from '#lib/signOut.ts';

	let { children } = $props();

	onMount(followSignOut);
</script>

<Toasts />
{@render children()}
