import {chromium} from 'playwright';
import {createServer} from 'node:http';
import {readFile, mkdir} from 'node:fs/promises';
import {resolve, relative, extname} from 'node:path';
import assert from 'node:assert/strict';

const folder = resolve(process.env.MAKEPROFILES_UI_DIST || '../../../makeprofiles_ui/dist/make-profile');
const screenshots = process.env.MAKEPROFILES_TEST_SCREENSHOTS;
const index = await readFile(resolve(folder,'index.html'));
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json'};
const server = createServer(async (request,response) => {
    const target = resolve(folder, '.' + new URL(request.url,'http://localhost').pathname);
    if (relative(folder,target).startsWith('..')) { response.writeHead(400).end(); return; }
    try {
        const contents = await readFile(target);
        response.writeHead(200,{'Content-Type':mime[extname(target)] || 'application/octet-stream'}).end(contents);
    } catch {
        if (extname(target)) response.writeHead(404).end();
        else response.writeHead(200,{'Content-Type':'text/html'}).end(index);
    }
});

await new Promise(resolve => server.listen(0,'127.0.0.1',resolve));
const origin = 'http://127.0.0.1:' + server.address().port;
const browser = await chromium.launch({timeout:15_000});
try {
    const context = await browser.newContext();
    await context.addInitScript(() => {
        if (window !== window.top) return;
        if (!sessionStorage.getItem('logout-fixture')) {
            sessionStorage.setItem('token','mock-token');
            sessionStorage.setItem('userName','fixture');
            sessionStorage.setItem('userId','1');
        }
    });
    let saved;
    await context.route('**/*', route => {
        const request = route.request();
        const url = new URL(request.url());
        if (url.origin === origin) return route.continue();
        if (!url.pathname.includes('/career/') && !url.pathname.endsWith('/templates/get-all')) return route.abort();
        const path = url.pathname;
        let result = [];
        if (path.endsWith('/career/resumes/preview')) result = {html:'<html><head></head><body><h1>Fixture resume</h1><p>Example summary</p></body></html>'};
        if (path.endsWith('/career/resumes') && request.method() === 'POST') {
            const draft = request.postDataJSON();
            saved = {id:'fixture-id',title:draft.title,revision:0,draft:draft.profile};
            result = saved;
        } else if (path.endsWith('/career/resumes') && saved) result = [saved];
        if (path.endsWith('/career/resumes/fixture-id') && request.method() === 'PUT') {
            const draft = request.postDataJSON();
            saved = {id:'fixture-id',title:draft.title,revision:draft.revision+1,draft:draft.profile};
            result = saved;
        }
        if (path.endsWith('/career/resumes/fixture-id') && request.method() === 'GET') result = saved;
        return route.fulfill({status:200,json:result,headers:{'access-control-allow-origin':'*',
            'access-control-allow-methods':'GET, POST, PUT, DELETE, OPTIONS',
            'access-control-allow-headers':'authorization,content-type,username,userid'}});
    });
    const page = await context.newPage();
    page.setDefaultTimeout(15_000);
    page.on('pageerror', error => console.error(error.message));
    page.on('console', line => {
        if (line.type() === 'error') console.error(line.text());
    });
    await page.goto(origin + '/#/career', {waitUntil:'load',timeout:45_000});
    await page.getByRole('heading',{name:'Dashboard'}).waitFor();
    await page.getByRole('button',{name:'Create a resume'}).click();
    await page.getByLabel('Full name',{exact:true}).fill('Fixture Profile');
    await page.getByLabel('Summary',{exact:true}).fill('Example summary');
    await page.getByLabel('Template',{exact:true}).selectOption('Accessible');
    await page.getByText('Customize design and sections',{exact:true}).click();
    await page.getByLabel('Typeface',{exact:true}).selectOption('serif');
    await page.getByRole('button',{name:'Undo edit',exact:true}).click();
    await page.waitForFunction(() => document.querySelector('select[aria-label="Typeface"]')?.value === 'sans');
    assert.equal(await page.getByLabel('Typeface',{exact:true}).inputValue(),'sans');
    await page.getByRole('button',{name:'Redo edit',exact:true}).click();
    await page.waitForFunction(() => document.querySelector('select[aria-label="Typeface"]')?.value === 'serif');
    assert.equal(await page.getByLabel('Typeface',{exact:true}).inputValue(),'serif');
    await page.waitForResponse(response => response.request().method() === 'PUT' && response.url().endsWith('/fixture-id'));
    await page.frameLocator('iframe[title="Resume preview"]').getByText('Example summary').waitFor();
    for (const width of [360,390,768,1024,1366,1920]) {
        await page.setViewportSize({width,height:1000});
        const layout = await page.evaluate(() => ({
            actual: document.documentElement.scrollWidth,
            expected: innerWidth,
            offenders: [...document.querySelectorAll('body *')].filter(el =>
                el.getBoundingClientRect().right > innerWidth + 1 && !el.closest('nav')).slice(0, 8)
                .map(el => el.tagName + '.' + el.className)
        }));
        assert.ok(layout.actual <= layout.expected + 1, 'horizontal overflow at ' + width + ': ' + JSON.stringify(layout));
        if (screenshots && [390,1366].includes(width)) {
            await mkdir(screenshots,{recursive:true});
            await page.screenshot({path:resolve(screenshots, 'makeprofiles-editor-' + width + '.png'),fullPage:true});
        }
        if (width <= 390) {
            await page.getByRole('button',{name:'Preview',exact:true}).click();
            await page.frameLocator('iframe[title="Resume preview"]').getByText('Example summary').waitFor();
            if (screenshots && width === 390) {
                await page.screenshot({path:resolve(screenshots, 'makeprofiles-print-view-390.png'),fullPage:true});
            }
            await page.getByRole('button',{name:'Edit',exact:true}).click();
            await page.getByLabel('Full name',{exact:true}).waitFor();
        }
    }
    await page.reload({waitUntil:'domcontentloaded'});
    await page.getByRole('button',{name:'Untitled resume'}).click();
    assert.equal(await page.getByLabel('Full name',{exact:true}).inputValue(),'Fixture Profile');
    assert.equal(await page.getByLabel('Template',{exact:true}).inputValue(),'Accessible');
    await page.getByText('Customize design and sections',{exact:true}).click();
    assert.equal(await page.getByLabel('Typeface',{exact:true}).inputValue(),'serif');
    console.log('Mock API smoke passed: create, template and font changes, undo, redo, autosave, preview, return visit and six viewport widths.');
} finally {
    await browser.close();
    server.close();
}
