import {setTimeout as delay} from 'node:timers/promises';
const BASE_PRINT = [
    '@page{size:A4}',
    'html,body{overflow:visible!important}',
    'p,li,td,a{overflow-wrap:anywhere}',
    'h1,h2,h3,h4{break-after:avoid}',
    'img{max-width:100%}'
].join('\n');

const FIT_RULES = [
    'section:empty,p:empty,ul:empty,ol:empty{display:none}',
    'p{margin-block:0.25em!important}',
    'section{margin-block:0.4em!important}',
    'ul,ol{margin-block:0.25em!important} li{margin-block:0.1em!important}',
    'h1,h2,h3,h4{margin-block:0.35em!important}',
    'p,li,td{line-height:1.18!important}',
    '@page{margin:10mm}',
    'p,li,td{font-size:10pt!important}'
];

async function waitForAssets(page) {
    await Promise.race([
        page.evaluate(() => Promise.all([document.fonts.ready,
            ...Array.from(document.images, image => image.decode().catch(() => {}))]).then(() => undefined)),
        delay(3000, undefined, {ref:false})
    ]);
}

async function addPrintStyle(page, css) {
    await page.evaluate(styles => {
        const style = document.createElement('style');
        style.textContent = styles;
        document.head.append(style);
    }, css);
}

export async function renderA4(context, html, target, maxPages) {
    await context.route('**/*', route => route.abort());
    const page = await context.newPage();
    page.setDefaultTimeout(12_000);
    await page.setViewportSize({width:794,height:1123});
    await page.emulateMedia({media:'print'});
    const policy = "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:; font-src data:; base-uri 'none'; form-action 'none'\">";
    const documentHtml = /<head(?:\s[^>]*)?>/i.test(html)
        ? html.replace(/<head(?:\s[^>]*)?>/i, head => head + policy)
        : policy + html;
    await page.setContent(documentHtml, {waitUntil:'domcontentloaded', timeout:12_000});
    await addPrintStyle(page, BASE_PRINT);
    await waitForAssets(page);
    if (maxPages === 1) {
        for (const rule of FIT_RULES) {
            const fits = await page.evaluate(() => {
                const bounds = document.body.getBoundingClientRect();
                return Math.max(bounds.bottom, document.body.scrollHeight) <= 1122 &&
                    document.body.scrollWidth <= 794;
            });
            if (fits) break;
            await addPrintStyle(page, rule);
        }
    }
    return page.pdf({path:target, format:'A4', printBackground:true, preferCSSPageSize:false, timeout:15_000});
}
