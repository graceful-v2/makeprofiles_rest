const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

export function parseJob(body) {
    const job = JSON.parse(body);
    if (!UUID.test(job?.jobId) || typeof job.htmlContent !== 'string' ||
        job.htmlContent.length < 1 || job.htmlContent.length > 8_000_000 ||
        ![1, 2, 20].includes(job.maxPages)) {
        throw new Error('Invalid PDF job');
    }
    return job;
}
