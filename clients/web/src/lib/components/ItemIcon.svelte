<script lang="ts">
	import { itemIcon } from '#lib/art.ts';
	import Icon from './Icon.svelte';

	/** Always beside or labelled with the item's name, so the picture itself says nothing to a screen reader. */
	let { item, size = 32 }: { item: string; size?: number } = $props();

	const url = $derived(itemIcon(item));
</script>

{#if url}
	<img src={url} alt="" width={size} height={size} loading="lazy" decoding="async" />
{:else}
	<Icon name="backpack" {size} />
{/if}

<style>
	img {
		flex: none;
		image-rendering: pixelated;
	}
</style>
