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
    let saved, failSave=false, writes=0;
    await context.route('**/*', route => {
        const request = route.request();
        const url = new URL(request.url());
        if (url.origin === origin && !url.pathname.startsWith('/profilev2rest/')) return route.continue();
        if (!url.pathname.includes('/career/') && !url.pathname.endsWith('/templates/get-all')) return route.abort();
        const path = url.pathname;
        let result = [];
        if(path.endsWith('/career/writing')) result={suggestion:'Reviewed example'};
        if (path.endsWith('/career/resumes/preview')) result = {html:'<html><head></head><body><h1>Fixture resume</h1><p>Example summary</p></body></html>'};
        if (path.endsWith('/career/resumes') && request.method() === 'POST') {
            const draft = request.postDataJSON();
            saved = {id:'fixture-id',title:draft.title,revision:0,draft:draft.profile};
            result = saved;
        } else if (path.endsWith('/career/resumes') && saved) result = [saved];
        if (path.endsWith('/career/resumes/fixture-id') && request.method() === 'PUT') {
            writes++;
            if(failSave) return route.fulfill({status:500,json:{message:'Fixture failure'}});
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
    const button=name=>page.getByRole('button',{name,exact:true});
    await button('Save Resume').click();
    await page.getByText(/Saved successfully/).waitFor();
    const count=writes;
    await page.waitForTimeout(950);
    assert.equal(writes,count);
    failSave=true;
    await page.getByLabel('Phone',{exact:true}).fill('5550101');
    await button('Save Resume').click();
    await button('Retry').waitFor();
    assert.equal(await page.getByLabel('Phone',{exact:true}).inputValue(),'5550101');
    assert.equal(await page.evaluate(()=>window.dispatchEvent(new Event('beforeunload',{cancelable:true}))),false);
    failSave=false;
    await button('Retry').click();
    await page.getByText(/Saved successfully/).waitFor();
    assert.equal(saved.draft.mobileNumber,'5550101');
    await page.getByLabel('Workspace theme').selectOption({label:'Elegant Violet'});
    await button('Suggest a summary').click();
    await button('Dismiss').click();
    assert.equal(await page.getByLabel('Summary',{exact:true}).inputValue(),'Example summary');
    await button('Suggest a summary').click();
    await button('Use as summary').click(); await page.waitForFunction(()=>document.querySelector('textarea[aria-label=Summary]').value==='Reviewed example');
    assert.equal(await page.getByLabel('Summary',{exact:true}).inputValue(),'Reviewed example');
    await button('Undo').click();

    await page.locator('summary').filter({hasText:/Skills/}).click();
    await button('+ Java').click();
    await page.getByLabel('Search skills').fill('Fixture skill');
    await button('Add skill').click();
    await button('Java ×').click();
    await page.getByLabel('Workspace theme').selectOption({label:'Professional Teal'});
    await page.getByLabel('Template',{exact:true}).selectOption('Accessible');
    await page.getByText('Customize design and sections',{exact:true}).click();
    await button('Move Education up').click();
    await page.waitForFunction(()=>document.querySelector('.editor-preview li:nth-child(2)')?.textContent.includes('Education'));
    await page.getByLabel('Typeface',{exact:true}).selectOption('serif');
    await page.getByRole('button',{name:'Undo edit',exact:true}).click();
    await page.waitForFunction(() => document.querySelector('select[aria-label="Typeface"]')?.value === 'sans');
    assert.equal(await page.getByLabel('Typeface',{exact:true}).inputValue(),'sans');
    await page.getByRole('button',{name:'Redo edit',exact:true}).click();
    await page.waitForFunction(() => document.querySelector('select[aria-label="Typeface"]')?.value === 'serif');
    assert.equal(await page.getByLabel('Typeface',{exact:true}).inputValue(),'serif');
    await page.waitForResponse(response => response.request().method() === 'PUT' && response.url().endsWith('/fixture-id'));
    await page.frameLocator('iframe[title="Resume preview"]').getByText('Example summary').waitFor();
    await page.getByText('Customize design and sections',{exact:true}).click();
    await page.mouse.move(0,0);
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
            await page.evaluate(()=>window.scrollTo(0,0));
            await page.waitForTimeout(400);
            await page.screenshot({path:resolve(screenshots, 'makeprofiles-editor-' + width + '.png'),fullPage:false});
        }
        if (width <= 390) {
            await page.getByRole('button',{name:'Preview',exact:true}).click();
            await page.frameLocator('iframe[title="Resume preview"]').getByText('Example summary').waitFor();
            if (screenshots && width === 390) {
                await page.screenshot({path:resolve(screenshots, 'makeprofiles-print-view-390.png'),fullPage:false});
            }
            await page.getByRole('button',{name:'Edit',exact:true}).click();
            await page.getByLabel('Full name',{exact:true}).waitFor();
        }
    }
    assert.equal(saved.draft.skills,'Fixture skill');
    assert.equal(saved.draft.design.order[1],'education');
    await button('Settings').click();
    await page.goBack();
    await page.getByLabel('Full name',{exact:true}).waitFor();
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
