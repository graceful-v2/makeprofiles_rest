// Preload only in the disposable Windows PM2 smoke. Installed PM2 files are untouched.
const path = require('node:path');
const root = process.env.MAKEPROFILES_PM2_MODULE;
const id = process.env.MAKEPROFILES_PM2_TEST_ID;
if (process.platform !== 'win32' || process.env.MAKEPROFILES_DISPOSABLE_BROKER !== 'true' ||
    !root || !/^[a-f0-9]{12}$/.test(id) || !process.env.PM2_HOME) {
    throw new Error('The PM2 test preload requires isolated Windows configuration');
}
const key = require.resolve(path.join(root, 'paths.js'));
const original = require(key);
require.cache[key].exports = (...args) => {
    const result = original(...args);
    const prefix = '\\\\.\\pipe\\makeprofiles-test-' + id;
    return {...result, DAEMON_RPC_PORT:prefix + '-rpc', DAEMON_PUB_PORT:prefix + '-pub',
        INTERACTOR_RPC_PORT:prefix + '-interactor'};
};
