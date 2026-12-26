import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { chromium } from 'playwright';
import { renderA4 } from './render.mjs';
import { createRequire } from 'node:module';

const pdfjs = createRequire(import.meta.url)(resolve('../../../makeprofiles_ui/node_modules/pdfjs-dist/legacy/build/pdf.js'));
const directory = resolve(process.argv[2]);
const cases = JSON.parse(await readFile(resolve(directory,'manifest.json'),'utf8'));
const browser = await chromium.launch();
const normalize = text => text.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]/gu,'');
const results = [];
try {
    let index = 0;
    await Promise.all(Array.from({length:4}, async () => {
        while (index < cases.length) {
            const fixture = cases[index++];
            if (!fixture.rendered) { results.push({...fixture, error:'HTML rendering failed'}); continue; }
            const context = await browser.newContext({javaScriptEnabled:false});
            try {
                const html = await readFile(resolve(directory,fixture.file),'utf8');
                const pdf = await renderA4(context,html,undefined,fixture.scenario === 'minimal' ? 1 : 20);
                const document = await pdfjs.getDocument({data:new Uint8Array(pdf), useSystemFonts:true, verbosity:0}).promise;
                try {
                    const sizes = [];
                    const text = [];
                    let outside = 0;
                    for (let page=1;page<=document.numPages;page++) {
                        const current = await document.getPage(page);
                        const [, , width, height] = current.view;
                        sizes.push(Math.abs(width-595.28) <= 2 && Math.abs(height-841.89) <= 2);
                        const content = await current.getTextContent();
                        for (const item of content.items) {
                            if (!item.str?.trim()) continue;
                            text.push(item.str);
                            const [, , , ,x,y] = item.transform;
                            if (x < -1 || y < -1 || x + item.width > width + 1 || y > height + 1) outside++;
                        }
                    }
                    const actual = normalize(text.join(' '));
                    const source = normalize(await context.pages()[0].evaluate(() => document.body.innerText));
                    const expected = ['Morgan Fixture','morgan@example.invalid','1234567890'];
                    if (fixture.scenario !== 'minimal') expected.push('Example Employer','Example Institute','Research');
                    const missing = expected.filter(value => !actual.includes(normalize(value)));
                    results.push({...fixture, pages:document.numPages, a4:sizes.every(Boolean), outside, missing,
                        textCoverage: source ? Math.min(1, actual.length/source.length) : 0,
                        fit: fixture.scenario !== 'minimal' || document.numPages === 1});
                } finally { await document.destroy(); }
            } catch (error) {
                results.push({...fixture,error:error.message});
            } finally { await context.close(); }
        }
    }));
} finally { await browser.close(); }
results.sort((a,b)=>a.file.localeCompare(b.file));
await writeFile(resolve(directory,'results.json'),JSON.stringify(results,null,2));
const passing = results.filter(row=>!row.error && row.a4 && row.fit && row.outside === 0 && !row.missing.length && row.textCoverage > 0.98);
console.log(JSON.stringify({templates:new Set(cases.map(row=>row.template)).size,fixtures:results.length,
    pass:passing.length, reviewedLayouts:results.filter(row=>row.a4).length, issues:results.length-passing.length}));
