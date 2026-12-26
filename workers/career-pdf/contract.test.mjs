import {test} from 'node:test';
import assert from 'node:assert/strict';
import {parseJob} from './contract.mjs';

const fixture = {jobId: 'dc691483-9838-4c91-a1ca-cf8ec78da012', htmlContent: '<p>Test</p>', maxPages: 1};
test('accepts the Spring publisher payload', () => {
    assert.deepEqual(parseJob(JSON.stringify(fixture)), fixture);
});
test('rejects unsafe filenames and unsupported page limits', () => {
    assert.throws(() => parseJob(JSON.stringify({...fixture, jobId: '../file'})));
    assert.throws(() => parseJob(JSON.stringify({...fixture, maxPages: 100})));
});
