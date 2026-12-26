module.exports = {
    apps: [{
        name: 'makeprofiles-career-pdf',
        cwd: __dirname,
        script: 'worker.mjs',
        exec_mode: 'fork',
        instances: 3,
        restart_delay: 3000,
        min_uptime: '10s',
        max_restarts: 10
    }]
};
