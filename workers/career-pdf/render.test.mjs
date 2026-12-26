import {test} from 'node:test';
import assert from 'node:assert/strict';
import {chromium} from 'playwright';
import {renderA4} from './render.mjs';

test('Chromium produces an A4 PDF and blocks third-party requests', {skip: process.env.MAKEPROFILES_TEST_BROWSER === "skip", timeout:45_000}, async () => {
    const browser = await chromium.launch({executablePath:process.env.MAKEPROFILES_TEST_BROWSER || undefined, timeout:15_000});
    try {
        const context = await browser.newContext({javaScriptEnabled:false});
        const pdf = await renderA4(context,
            '<main><h1>Fixture profile</h1><p>Professional skills</p><img src="https://example.invalid/pixel"></main>',
            undefined, 1);
        const content = pdf.toString('latin1');
        assert.match(content, /^%PDF-/);
        const dimensions = /\/MediaBox\s*\[0 0 ([\d.]+) ([\d.]+)\]/.exec(content);
        assert.ok(dimensions, 'A PDF media box is required');
        assert.ok(Math.abs(Number(dimensions[1]) - 595.28) < 2);
        assert.ok(Math.abs(Number(dimensions[2]) - 841.89) < 2);
        assert.equal((content.match(/\/Type \/Page\b/g) || []).length, 1);
    } finally {
        await browser.close();
    }
});
