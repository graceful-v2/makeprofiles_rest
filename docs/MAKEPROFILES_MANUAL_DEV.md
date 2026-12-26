# Isolated MakeProfiles DEV on Windows

Use PowerShell 7 on the MakeProfiles feature branches. The launcher requires Java 17, Maven, Node, npm, the installed Windows MySQL and RabbitMQ distributions, Erlang, and the locally installed PM2 CLI. It uses new temporary data directories and dynamic loopback ports. RabbitMQ gets a dedicated DEV node and a dedicated DEV virtual host. The three workers use a disposable PM2 home and private named pipes.

## Build

```powershell
Set-Location C:\Users\afroz\IdeaProjects\makeprofiles_rest
mvn.cmd -DskipTests package
Set-Location .\workers\career-pdf
npm.cmd ci
npx.cmd playwright install chromium --only-shell

Set-Location C:\Users\afroz\IdeaProjects\makeprofiles_ui
npm.cmd ci --legacy-peer-deps
node.exe node_modules/@angular/cli/bin/ng.js build --configuration development,isolated --output-path dist/make-profile-isolated
```

## Start and test

In the terminal that will own the stack, run:

```powershell
Set-Location C:\Users\afroz\IdeaProjects\makeprofiles_rest
.\scripts\Start-CareerDev.ps1
```

Keep this terminal running. Open the printed URL in a browser. The UI proxies only its relative MakeProfiles API path to the isolated Spring instance. The launcher runs a temporary copy of the WAR so Maven can rebuild independently. Restart the stack to load a rebuilt WAR. Registration seeds two synthetic credits in this database only, so that PDF purchase and repeat download can be tested before enabling payment. Use fictional candidate data.

To run the automated browser journey against that instance, copy the printed path to its DEV state file.

```powershell
Set-Location C:\Users\afroz\IdeaProjects\makeprofiles_rest\workers\career-pdf
$statePath = 'PASTE_THE_PRINTED_DEV_STATE_PATH'
node.exe dev-journey.mjs $statePath
```

This is a real Angular, Spring Boot, MySQL, RabbitMQ and Chromium journey. External requests from the test browser are blocked. The test creates a fictional account, edits an Accessible resume, checks the PDF, purchases it with a synthetic credit, signs out, signs back in and compares the repeat download byte for byte.

## Provider configuration

The default launcher keeps provider integrations off. Set approved values directly in the launching shell using your credential manager. Do not place credentials in the state file, SQL fixtures or shell history.

| Option | Required process configuration |
|---|---|
| `-EnableAi` | `MAKEPROFILES_CAREER_AI_KEY`. Optionally set `MAKEPROFILES_CAREER_AI_MODEL`. This enables the career writing provider. Existing legacy extraction has separate configuration. |
| `-EnableRazorpayTest` | `MAKEPROFILES_RAZORPAY_KEY` with the test prefix and `MAKEPROFILES_RAZORPAY_SECRET`. Optional signed test webhook handling uses `MAKEPROFILES_RAZORPAY_WEBHOOK_SECRET` and requires an approved, reachable DEV endpoint. |

For example, after injecting approved test credentials:

```powershell
.\scripts\Start-CareerDev.ps1 -EnableAi -EnableRazorpayTest
```

Use a fictional prompt and a provider test payment. Google OAuth uses fixture settings, and password-reset mail is routed to loopback. Testing either flow requires approved DEV configuration.

## Verification

The isolated setup applied seven migrations with four data assertions. Three PM2-supervised workers processed six broker fixtures and moved a malformed request to the dead-letter queue. The Chromium journey verified registration, draft persistence, A4 size and PDF readability, one-credit purchase, sign-out and token invalidation, returning login, repeat download with identical bytes and no second charge, and final sign-out.

With template export enabled, all 12 Maven tests passed. The PDF worker suite passed all three tests. Chromium verified 174 layout and text fixtures across 58 source templates. The Angular isolated build succeeded.

With integrations off, both the AI writing endpoint and the Razorpay order endpoint returned HTTP 503. Live AI verification requires an approved OpenAI key. Razorpay checkout and capture verification require an approved test key and secret. Testing signed webhook delivery additionally requires a test webhook secret and an approved reachable DEV endpoint.

## Stop

Create the exact stop marker recorded in the DEV state file from a second terminal.

```powershell
$state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
New-Item -ItemType File -Path $state.stopFile
```

The owning script shuts down its UI, REST, MySQL, PM2 workers and RabbitMQ node, then restores process-scope configuration. The disposable directories and logs remain available for inspection. A new run gets fresh data.
