# Local verification and deployment notes

## Builds and tests

- REST checks use Java 17 and Maven. Run `mvn.cmd -Dtest=CareerContractsTest -DskipTests=false package`.
- UI build uses `npm.cmd ci --legacy-peer-deps` and `npm.cmd run build`. The existing lock omitted platform metadata needed for installation and was regenerated.
- For the worker, run `npm.cmd ci`, `npx.cmd playwright install chromium --only-shell` and `npm.cmd test` inside `workers/career-pdf`.
- Run `scripts/Test-CareerMigrations.ps1` with native MySQL 8.0. It creates a disposable named-pipe-only server in the temporary directory, applies migration files and stops that process.
- Pass `-ApiSmoke` after building the WAR to test the application against a disposable loopback database with synthetic accounts.
- Build the UI and run `node.exe ui-smoke.mjs` within the worker directory. Optional `MAKEPROFILES_TEST_SCREENSHOTS` specifies the output directory. This test intercepts external network traffic and uses fixtures.

The Angular development build and Maven WAR build passed. Eight Java tests and three Node tests passed. The browser smoke passed at 360, 390, 768, 1024, 1366 and 1920 px, including the mobile edit and preview switch. The disposable broker smoke processed six worker fixtures and dead-lettered a malformed message. The integrated smoke also verified account creation, login, password redaction, logout, cross-account draft isolation, A4 generation and two purchase-and-download attempts that consumed one synthetic credit total.

## Environment variables

| Area | Names |
|---|---|
| Database | MAKEPROFILES_DB_URL, MAKEPROFILES_DB_USER, MAKEPROFILES_DB_PASSWORD |
| Authentication | MAKEPROFILES_JWT_KEY (base64, at least 32 decoded bytes), MAKEPROFILES_UI_ORIGIN, MAKEPROFILES_GOOGLE_CLIENT_ID, MAKEPROFILES_GOOGLE_CLIENT_SECRET |
| Mail | MAKEPROFILES_MAIL_USER, MAKEPROFILES_MAIL_PASSWORD, MAKEPROFILES_MAIL_FROM. Set Spring Mail host and port for the approved test relay. |
| Broker | MAKEPROFILES_RABBIT_HOST, MAKEPROFILES_RABBIT_USER, MAKEPROFILES_RABBIT_PASSWORD, MAKEPROFILES_RABBIT_VHOST |
| PDF | MAKEPROFILES_PDF_WORKER_ENABLED, MAKEPROFILES_PDF_STORE, MAKEPROFILES_WORKER_AMQP_URL |
| Legacy PDF | MAKEPROFILES_LEGACY_PDF_STORE, MAKEPROFILES_LEGACY_PDF_LISTENER_ENABLED |
| Razorpay | MAKEPROFILES_PAYMENTS_ENABLED, MAKEPROFILES_RAZORPAY_KEY, MAKEPROFILES_RAZORPAY_SECRET, MAKEPROFILES_RAZORPAY_WEBHOOK_SECRET |
| AI | MAKEPROFILES_CAREER_AI_KEY, MAKEPROFILES_CAREER_AI_MODEL. Existing extraction continues to use the existing environment configuration. |
| Job feed | MAKEPROFILES_JOBS_ENABLED, MAKEPROFILES_GREENHOUSE_BOARD, MAKEPROFILES_GREENHOUSE_COMPANY, MAKEPROFILES_JOB_SYNC_INTERVAL_MS, MAKEPROFILES_JOB_RETENTION_HOURS, MAKEPROFILES_APIFY_DATASET, MAKEPROFILES_APIFY_TOKEN, MAKEPROFILES_APIFY_LIMIT |

Inject secret values through the environment. The worker AMQP URI is a configuration value. Use a dedicated vhost and isolated directory for testing, and percent-encode the credential and vhost segments. Use the same PDF directory for the test REST app and worker. Disable the legacy listener in that vhost.

`scripts/Test-CareerWorkers.ps1` launches a disposable loopback-only RabbitMQ node, verifies exactly three Node consumers, checks six completed jobs and stops its test processes. PM2 requires access to the approved Windows supervisor for the target environment.

Pass `-ApiSmoke` after building the WAR to include Spring, MySQL, PDF preview, single-credit purchase and repeat downloads in the same disposable worker run.

An approved Apify dataset must include id, title, company, location, applicationUrl and skills. Verify redistribution permissions before enabling the feed. The connector only reads this dataset.

Provider references include the [Razorpay integration guide](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps), [Greenhouse Job Board API](https://docs.greenhouse.io/job-board.html), [Apify dataset items API](https://docs.apify.com/api/v2/dataset-items-get), [Lever postings API](https://github.com/lever/postings-api), [Ashby postings API](https://developers.ashbyhq.com/docs/public-job-posting-api) and [Remotive API terms](https://remotive.com/remote-jobs/api).

## Manual verification

1. Apply V001 through V007 in order to an isolated baseline schema before launching REST. Create synthetic test accounts and credit balances.
2. Open the application hash route `/#/career` after signing in. Try `/#/career/start` for tab-local guest drafts, then register or sign in and choose Continue guest draft.
3. Create and edit a resume, switch templates, then reload to verify autosave. Test on a phone and desktop. Upload synthetic PDF/DOCX files and review extracted data.
4. Start the isolated broker, REST process and worker. Prepare an A4 PDF, purchase it with a synthetic credit and repeat the download. Check entitlements across login and an unrelated account. Test a missing or overflowing PDF and confirm the credit balance is unchanged.
5. Configure only authorized test provider credentials. Verify rejection of invalid Razorpay signatures and additional grants on callback replay. Verify approved job listing visibility, expired listings and external application tracking.
6. Complete the outstanding regression and data compatibility checks before any production release decision.

## API inventory

| Function | Routes |
|---|---|
| Session | `POST /auth/logout` |
| Drafts | `GET, POST /career/resumes`, `GET, PUT /career/resumes/{id}` |
| Resume import and preview | `POST /career/resumes/import`, `POST /career/resumes/preview` |
| PDF versions | `POST /career/resumes/{id}/generate`, `GET /career/resumes/{id}/versions` |
| PDF job | `GET /career/resumes/jobs/{id}`, `GET /career/resumes/jobs/{id}/preview` |
| Credit entitlement | `POST /career/resumes/jobs/{id}/purchase`, `GET /career/resumes/jobs/{id}/download` |
| AI and quality | `POST /career/writing`, `POST /career/analysis` |
| Saved work | `GET, POST /career/work`, `DELETE /career/work/{id}` |
| Jobs | `GET /career/jobs`, `GET /career/recommended-jobs`, `PUT, DELETE /career/jobs/{id}/saved` |
| Application tracking | `PUT /career/jobs/{id}/application`, `GET /career/applications` |
| Settings | `GET, PUT /career/visibility`, `GET /career/entitlements` |
| Checkout | `POST /payment/generate-order`, `POST /payment/save`, `POST /payment/webhook`, `POST /payment/recover/{orderId}`, `GET /payment/history` |

## Deployment and rollback

Use staging first. Back up both schema and data, record deployed build versions and apply additive SQL scripts in order before running the new REST binary. Never enable a new queue worker against an existing production vhost without explicit release authorization. Keep provider flags disabled until verification completes.

For rollback, disable the new worker, scheduled provider sync and checkout. Restore the prior UI and REST artifacts through the approved release process and retain the additive tables and generated files for reconciliation. BCrypt changes and consumed credits are data changes, so an older release requires a tested compatibility strategy before it can read upgraded accounts. Do not reverse bcrypt or restore reversible passwords. Restore a database backup only with a planned reconciliation of intervening writes.

## Template and Windows verification

See the [isolated manual DEV runbook](MAKEPROFILES_MANUAL_DEV.md) for build, start, Chromium journey and shutdown commands.

Run the Java template export with a temporary directory and `-Dmakeprofiles.matrixDir`, then run `node.exe template-matrix.mjs <directory>` from workers/career-pdf after installing the UI dependencies and Chromium. The [template matrix report](MAKEPROFILES_TEMPLATE_MATRIX.md) records the fixture checks and source coverage.

Run `scripts/Test-CareerWorkers.ps1 -Pm2Smoke -ApiSmoke` with the built WAR to verify the isolated PM2, broker and MySQL pipeline. The preload changes named-pipe paths only for the disposable daemon and its clients. It does not edit installed PM2 files.

Run `scripts/Test-CareerEnvironment.ps1 -Component Worker -RequirePersistent` in the intended Windows account to assert process configuration is backed by User or Machine variables. The script displays presence flags only. If the service manager injects environment variables, verify that configuration from an authorized session running under the intended identity without printing values.

Additional APIs are GET /career/resumes/jobs/{id}/analysis for the owned PDF readability report and GET /career/hurecom/applications for authenticated historical records.
