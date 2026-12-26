import amqp from 'amqplib';
import {chromium} from 'playwright';
import {access, mkdir, rename, rm} from 'node:fs/promises';
import {resolve} from 'node:path';
import {randomUUID} from 'node:crypto';
import {parseJob} from './contract.mjs';
import {renderA4} from './render.mjs';

const {MAKEPROFILES_WORKER_AMQP_URL: broker, MAKEPROFILES_PDF_STORE: directory} = process.env;
if (!broker || !directory) throw new Error('Configure the broker and PDF storage before startup');

const requestQueue = 'mp.career.pdf.request';
const responseQueue = 'mp.career.pdf.response';
const store = resolve(directory);
await mkdir(store, {recursive: true});
const browser = await chromium.launch();
const connection = await amqp.connect(broker);
connection.on('error', () => process.exit(1));
connection.on('close', () => process.exit(1));
const channel = await connection.createConfirmChannel();
channel.on('error', () => process.exit(1));
channel.on('return', () => process.exit(1));
await channel.prefetch(1);

async function report(jobId, state) {
    channel.sendToQueue(responseQueue, Buffer.from(JSON.stringify({jobId, state})), {
        persistent: true, mandatory: true, contentType: 'application/json'
    });
    await channel.waitForConfirms();
}

async function render(job, target) {
    const context = await browser.newContext({javaScriptEnabled: false, serviceWorkers: 'block'});
    const temporary = target + '.' + randomUUID() + '.tmp';
    try {
        await renderA4(context, job.htmlContent, temporary, job.maxPages);
        await rename(temporary, target);
    } finally {
        await context.close();
        await rm(temporary, {force: true});
    }
}

await channel.consume(requestQueue, message => {
    if (!message) return;
    void processJob(message).catch(() => process.exit(1));
});

async function processJob(message) {
    let job;
    try {
        job = parseJob(message.content);
    } catch {
        channel.nack(message, false, false);
        return;
    }
    await report(job.jobId, 'PROCESSING');
    const target = resolve(store, job.jobId + '.pdf');
    try {
        if (!(await access(target).then(() => true, () => false))) await render(job, target);
    } catch {
        if (message.fields.redelivered) {
            await report(job.jobId, 'FAILED');
            channel.nack(message, false, false);
        } else {
            channel.nack(message, false, true);
        }
        return;
    }
    await report(job.jobId, 'COMPLETED');
    channel.ack(message);
}
