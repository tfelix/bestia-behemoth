<script lang="ts">
	// Every sentence here is a promise. Before changing one, check it against the login server and this site.
	const facts = [
		{
			title: 'A name and a passkey',
			text: 'Your account is only an account name you choose and a passkey. We have no email address, no password, no real name and no phone number. The private key of your passkey never leaves your device. Our server keeps only the public key.'
		},
		{
			title: 'No image puzzles',
			text: 'We stop bots with a small proof-of-work check (ALTCHA) that we host ourselves. Your device solves a small puzzle. There are no image puzzles, no Google reCAPTCHA, no third-party service and no cookies.'
		},
		{
			title: 'IP addresses',
			text: 'We use IP addresses only to stop abuse. We keep them in memory for a short time. We do not store them with your account.'
		},
		{
			title: 'This website',
			text: 'This website sets no cookies. It loads nothing from other servers.'
		}
	];
</script>

<section id="privacy" class="wrap privacy">
	<div class="intro">
		<p class="eyebrow">Made in the EU</p>
		<h2>Built in the EU, privacy first</h2>
		<p class="lead">
			Bestia is developed in the European Union. We build it with very strict privacy in mind. There is no
			user tracking, no analytics and no ads. There are no third-party trackers. We collect no information that
			identifies you.
		</p>
	</div>
	<ul class="facts">
		{#each facts as fact (fact.title)}
			<li>
				<div class="bar"></div>
				<h3>{fact.title}</h3>
				<p>{fact.text}</p>
			</li>
		{/each}
	</ul>
</section>

<style>
	/* The news section below brings its own top padding. */
	.privacy {
		padding-top: 7rem;
	}

	.intro {
		max-width: 42rem;
	}

	h2 {
		margin-top: 0.75rem;
		font-size: 2.25rem;
		line-height: 2.5rem;
	}

	.lead {
		margin-top: 1.5rem;
		font-size: 1.125rem;
		line-height: 1.75rem;
		color: color-mix(in oklab, var(--foreground) 85%, transparent);
	}

	.facts {
		display: grid;
		gap: 1.5rem;
		margin-top: 3rem;
	}

	li {
		border: 1px solid var(--border);
		background: var(--card);
		padding: 1.5rem;
	}

	.bar {
		margin-bottom: 1rem;
		width: 2.5rem;
		height: 0.25rem;
		background: var(--accent);
	}

	h3 {
		font-size: 1.25rem;
		line-height: 1.75rem;
	}

	li p {
		margin-top: 0.5rem;
		line-height: 1.625rem;
		color: var(--muted-foreground);
	}

	@media (min-width: 40rem) {
		h2 {
			font-size: 3rem;
			line-height: 1;
		}

		.facts {
			grid-template-columns: repeat(2, 1fr);
		}
	}
</style>
