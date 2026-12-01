import { describe, expect, test } from 'bun:test';
import { ANDROID_INSTALL_URL, linuxArchitectures } from '../src/lib/content/downloads';
import { faqSchemaMainEntity, faqs, watchTogetherFaqAnswer } from '../src/lib/content/faqs';
import { csr as privacyCsr } from '../src/routes/privacy/+page';

test('links Android and Android TV downloads to the Plezy F-Droid repository', async () => {
	const downloadButtons = Bun.file(
		new URL('../src/lib/components/DownloadButtons.svelte', import.meta.url)
	);
	const scanPage = Bun.file(new URL('../src/routes/scan/+page.svelte', import.meta.url));

	expect(ANDROID_INSTALL_URL).toBe('https://openmediaclient.github.io/plezy/fdroid/');
	const pages = await Promise.all([downloadButtons.text(), scanPage.text()]);
	for (const page of pages) {
		expect(page).toContain('href={ANDROID_INSTALL_URL}');
	}
});

describe('Linux download inventory', () => {
	test('keeps a unique four-format artifact matrix for x64 and ARM64', () => {
		const artifactNames = linuxArchitectures.map((architecture) =>
			architecture.formats.map(({ url }) => url.slice(url.lastIndexOf('/') + 1))
		);

		expect(linuxArchitectures.map(({ label }) => label)).toEqual(['x64 (Intel/AMD)', 'ARM64']);
		expect(artifactNames).toEqual([
			[
				'plezy-linux-x64.deb',
				'plezy-linux-x64.rpm',
				'plezy-linux-x64.pkg.tar.zst',
				'plezy-linux-x64.tar.gz'
			],
			[
				'plezy-linux-arm64.deb',
				'plezy-linux-arm64.rpm',
				'plezy-linux-arm64.pkg.tar.zst',
				'plezy-linux-arm64.tar.gz'
			]
		]);

		const urls = linuxArchitectures.flatMap((architecture) =>
			architecture.formats.map(({ url }) => url)
		);
		expect(new Set(urls).size).toBe(8);
		expect(
			urls.every((url) =>
				url.startsWith('https://github.com/OpenMediaClient/plezy/releases/latest/download/')
			)
		).toBe(true);
	});
});

describe('route content contracts', () => {
	test('uses the same Watch Together answer in the visible FAQ and FAQ schema', () => {
		const visibleFaq = faqs.find(({ id }) => id === 'watch-together');
		expect(visibleFaq).toBeDefined();
		expect(visibleFaq?.answer).toBe(watchTogetherFaqAnswer);

		const schemaFaq = faqSchemaMainEntity.find(({ name }) => name === visibleFaq?.question);
		expect(schemaFaq).toBeDefined();
		expect(schemaFaq?.acceptedAnswer.text).toBe(watchTogetherFaqAnswer);
	});

	test('keeps the privacy route server-rendered without client hydration', () => {
		expect(privacyCsr).toBe(false);
	});
});
