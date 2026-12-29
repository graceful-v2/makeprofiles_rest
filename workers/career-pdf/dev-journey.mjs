import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { chromium } from 'playwright';

const state = JSON.parse(await readFile(process.argv[2], 'utf8'));
const origin = new URL(state.ui);
assert.equal(origin.hostname, '127.0.0.1');
assert.match(state.rabbitVhost, /^makeprofiles-dev-[a-f0-9]{12}$/);
const id = randomUUID().slice(0, 8);
const user = 'careerdev' + id;
const title = 'DEV resume ' + id;
const password = 'Local!' + randomUUID();
const browser = await chromium.launch();
const context = await browser.newContext({acceptDownloads:true});
try {
  await context.route('**/*', route => new URL(route.request().url()).origin === origin.origin
    ? route.continue() : route.abort());
  const page = await context.newPage();
  page.setDefaultTimeout(20_000);
  page.on('dialog', dialog => dialog.accept());
  const input = name => page.locator('[formcontrolname="' + name + '"]');
  const api = '/profilev2rest';
  const track = (method, path) => page.waitForResponse(response =>
    response.request().method() === method && new URL(response.url()).pathname === api + path);
  const checkStatus = async (pending, expected) => {
    const response = await pending;
    assert.equal(response.status(), expected, 'Unexpected response on ' + new URL(response.url()).pathname);
    return response;
  };
  async function downloadPdf() {
    const pending = page.waitForEvent('download');
    await page.getByRole('button', {name:'Download PDF', exact:true}).click();
    const download = await pending;
    const data = await readFile(await download.path());
    const content = data.toString('latin1');
    assert.match(content, /^%PDF-/);
    const dimensions = [...content.matchAll(/\/MediaBox\s*\[0 0 ([\d.]+) ([\d.]+)\]/g)];
    assert.ok(dimensions.length > 0, 'The PDF should declare page dimensions');
    for (const [, width, height] of dimensions) {
      assert.ok(Math.abs(Number(width) - 595.28) < 2 && Math.abs(Number(height) - 841.89) < 2,
        'The downloaded PDF should be A4');
    }
    return createHash('sha256').update(data).digest('hex');
  }
  async function logout() {
    const pending = track('POST', '/auth/logout');
    await page.getByRole('button', {name:/Sign out$/}).click();
    await checkStatus(pending, 204);
    await page.waitForFunction(() => sessionStorage.getItem('token') === null);
  }

  await page.goto(origin.origin + '/#/create-account', {waitUntil:'domcontentloaded'});
  await input('name').fill('Career DEV Fixture');
  await input('mobileNumber').fill(String(7000000000 + (parseInt(id,16) % 999999999)));
  await input('email').fill(user + '@example.invalid');
  await input('userName').fill(user);
  await input('password').fill(password);
  const registration = track('POST', '/user/create');
  await page.getByRole('button', {name:'Create Account', exact:true}).click();
  assert.ok([200,201].includes((await registration).status()), 'Registration did not succeed');
  await page.getByRole('heading', {name:'Dashboard', exact:true}).waitFor();

  await page.getByRole('button', {name:'Create a resume', exact:true}).click();
  await page.getByLabel('Resume name', {exact:true}).fill(title);
  await page.getByLabel('Full name', {exact:true}).fill('Career DEV Fixture');
  await page.getByLabel('Email', {exact:true}).fill(user + '@example.invalid');
  await page.getByLabel('Template', {exact:true}).selectOption('Accessible');
  await page.getByRole('textbox', {name:'Summary', exact:true}).fill('Synthetic profile for the isolated candidate journey.');
  await page.frameLocator('iframe[title="Resume preview"]').getByText('Career DEV Fixture').waitFor();
  await page.getByRole('button', {name:'Generate PDF', exact:true}).click();
  const purchase = page.getByRole('button', {name:'Use one credit', exact:true});
  await purchase.waitFor({timeout:45_000});
  await page.getByRole('button', {name:'Check PDF readability', exact:true}).click();
  await page.getByText('Candidate name is extractable · Passed').waitFor();
  if (process.env.MAKEPROFILES_TEST_SCREENSHOTS) {
    const folder = process.env.MAKEPROFILES_TEST_SCREENSHOTS;
    await page.mouse.move(0, 0);
    for (const width of [1366,390]) {
      await page.setViewportSize({width,height:950});
      await page.evaluate(() => {
        window.scrollTo(0,0);
        document.querySelector('.editor-preview').scrollTop=0;
      });
      await page.waitForTimeout(400);
      await page.screenshot({path:folder+'/candidate-'+width+'.png'});
    }
    await page.setViewportSize({width:1366,height:950});
  }
  await purchase.click();
  const first = await downloadPdf();

  const firstToken = await page.evaluate(() => sessionStorage.getItem('token'));
  await logout();
  assert.equal((await context.request.get(origin.origin + api + '/career/resumes',
    {headers:{Authorization:'Bearer ' + firstToken}})).status(), 401);

  await page.goto(origin.origin + '/#/login', {waitUntil:'domcontentloaded'});
  await page.getByRole('button', {name:'User Name', exact:true}).click();
  await input('userName').fill(user);
  await input('password').fill(password);
  const returning = track('POST','/auth/login');
  await page.getByRole('button', {name:'Login', exact:true}).click();
  await checkStatus(returning, 200);
  await page.getByRole('button', {name:title,exact:true}).click();
  assert.equal(first, await downloadPdf(), 'Repeat download did not match the purchased artifact');
  const token = await page.evaluate(() => sessionStorage.getItem('token'));
  const auth = {Authorization:'Bearer ' + token, userName:user,
    userId:await page.evaluate(() => sessionStorage.getItem('userId'))};
  const credits = await context.request.get(origin.origin + api + '/credits/get-available-credits', {headers:auth});
  assert.equal(credits.status(), 200);
  assert.equal(Number(await credits.json()), 1, 'Repeat download changed the DEV credit balance');
  if (!state.aiEnabled) {
    assert.equal((await context.request.post(origin.origin + api + '/career/writing', {headers:auth,
      data:{operation:'Summary',context:'Synthetic developer for a local test.'}})).status(),503);
  }
  if (!state.razorpayTestEnabled) {
    assert.equal((await context.request.post(origin.origin + api + '/payment/generate-order',
      {headers:auth,data:{amount:1000}})).status(),503);
  }
  await logout();
  console.log('DEV journey passed: registration, autosave, real A4 PDF, readability, purchase, logout, returning login, byte-identical repeat download, one credit, and final logout.');
} finally {
  await browser.close();
}
