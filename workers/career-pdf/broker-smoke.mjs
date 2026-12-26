import {randomUUID} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import assert from 'node:assert/strict';
import amqp from 'amqplib';

const broker = process.env.MAKEPROFILES_WORKER_AMQP_URL;
const store = process.env.MAKEPROFILES_PDF_STORE;
if (!broker || !store || process.env.MAKEPROFILES_DISPOSABLE_BROKER !== 'true')
    throw new Error('Requires a disposable test broker');
const target = new URL(broker);
if (target.hostname !== '127.0.0.1' || target.port === '5672' || !target.port)
    throw new Error('Requires a dedicated loopback AMQP port');

const connection = await amqp.connect(broker);
const channel = await connection.createConfirmChannel();
const request = 'mp.career.pdf.request';
const response = 'mp.career.pdf.response';
try {
    for (const name of [request,response]) {
        await channel.assertQueue(name + '.dead', {durable:true});
        await channel.assertQueue(name, {durable:true, deadLetterExchange:'', deadLetterRoutingKey:name+'.dead'});
    }
    if (process.argv[2] === 'setup') {
        console.log('Disposable request, response and dead-letter queues declared.');
    } else {
        let consumers;
        for (let attempt=0; attempt<30; attempt++) {
            consumers = (await channel.checkQueue(request)).consumerCount;
            if (consumers === 3) break;
            await delay(500);
        }
        assert.equal(consumers, 3, 'Expected exactly three consumers');
        const jobs = Array.from({length:6}, () => ({jobId:randomUUID(),maxPages:1,
            htmlContent:'<!doctype html><html><head></head><body><h1>Worker smoke</h1><p>Fixture</p></body></html>'}));
        const ids = new Set(jobs.map(job => job.jobId));
        for (const job of jobs) channel.sendToQueue(request,Buffer.from(JSON.stringify(job)),{persistent:true});
        await channel.waitForConfirms();
        const completed = new Set();
        const deadline = Date.now()+40_000;
        while (completed.size < jobs.length && Date.now()<deadline) {
            const message = await channel.get(response);
            if (!message) { await delay(250); continue; }
            const result = JSON.parse(message.content.toString());
            assert.ok(ids.has(result.jobId));
            assert.notEqual(result.state, 'FAILED');
            if (result.state === 'COMPLETED') {
                const pdf = await readFile(resolve(store,result.jobId+'.pdf'));
                assert.equal(pdf.subarray(0,5).toString(),'%PDF-');
                completed.add(result.jobId);
            }
            channel.ack(message);
        }
        assert.equal(completed.size,jobs.length);
        assert.equal((await channel.checkQueue(request+'.dead')).messageCount,0);
        channel.sendToQueue(request, Buffer.from(JSON.stringify({jobId:'invalid'})), {persistent:true});
        await channel.waitForConfirms();
        for (let attempt=0; attempt<20 && (await channel.checkQueue(request+'.dead')).messageCount !== 1; attempt++)
            await delay(250);
        assert.equal((await channel.checkQueue(request+'.dead')).messageCount,1);
        console.log('Three RabbitMQ consumers processed six PDF jobs and dead-lettered a malformed request.');
    }
} finally {
    await channel.close();
    await connection.close();
}
