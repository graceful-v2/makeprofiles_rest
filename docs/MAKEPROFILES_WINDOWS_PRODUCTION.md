# Windows production deployment

The production workflows require an authorized Windows X64 self-hosted runner registered for each repository or an organization runner group granting both repositories access. Assign the additional label `makeprofiles-production` only to the intended production host. Configure deployment protection and required reviewers in the REST `makeprofiles-production` environment and the UI `production` environment. Deployments are manual from master.

## Provisioning

Verify the dedicated `MakeProfilesProd` Windows service and production environment. Run `scripts/Get-MakeProfilesProductionInventory.ps1` on VMI3272481 to inspect NSSM and identify the Java listener without displaying raw arguments. The deployment expects NSSM to launch Java directly with `-jar`. It resolves relative WAR paths against `AppDirectory` and checks that the configured WAR and the running listener agree. A classpath, argument file or exploded deployment requires a reviewed deployment procedure before the workflow can run. Confirm HURECOM uses a separate artifact, especially if the working directory is shared.

Verify the existing MakeProfiles UI directory and confirm it contains only the MakeProfiles application. Grant the runner identity access to those paths, the dedicated service control rights and a protected backup directory. Install Java 17, Maven, Node 20 and npm as required by the respective jobs. Compare free space with the size of the WAR, UI, database and PDF backups and the runner build workspace. Use approved protected backup storage when the system drive lacks capacity.

Set these production environment variables in GitHub to non-secret values.

| Variable | Value |
| --- | --- |
| MP_REST_SERVICE | Dedicated Windows service name |
| MP_REST_WAR | Absolute existing live WAR path |
| MP_REST_HEALTH_URL | `http://127.0.0.1:8081/templates/get-all`, with HTTP 200 and a populated template catalog |
| MP_UI_LIVE | Absolute existing MakeProfiles UI directory |
| MP_UI_HEALTH_URL | `https://makeprofiles.com/make-profile/`, resolved to the local Nginx listener by the deployment check |
| MP_BACKUP_ROOT | Protected existing backup directory |
| MP_BACKUP_MANIFEST | Absolute path to the verified backup manifest |

The REST manifest is JSON with `mysql` and `pdf` objects, each containing an absolute `path` to a backup archive and its `sha256` hash. Use the latest successful scheduled MySQL backup that covers MakeProfiles and meets the recovery policy. Match the backup hash to the artifact in the successful isolated restore record. Set `restoreVerified` to true only after verifying that record and purchased PDF backup coverage. Keep backups recent and protected under the organization's retention policy.

On VMI3272481, run `scripts/New-MakeProfilesBackupManifest.ps1` with the backup paths, hashes from the restore and PDF coverage records, the scheduler's completion time, and the approved maximum backup age. The script verifies both hashes and copies the current WAR and scoped UI into the protected backup directory. Use the printed path as `MP_BACKUP_MANIFEST` in the REST environment.

For the production upgrade using the scheduled SQL with SHA-256 `7925E5984360A607F604BB03F706529907FDEAC7E0668A6EC97F603B0AE8AFF1`, the operator approved skipping a fresh MySQL restore rehearsal. Run the same script with `-OperatorApprovedMySqlRestoreException -PdfCoverageVerified -ReleaseCommit <full REST master SHA>` in place of the verified-restore options. The manifest records `restoreVerified: false` and the release commit. Dispatch REST with both `readiness_verified` and `approved_mysql_restore_exception` set only after the remaining checks pass. The workflow verifies both backup hashes and rejects the exception for a different commit or SQL file.

Configure secrets in the service identity's approved secret store. Verify database credentials, JWT key, RabbitMQ host and dedicated vhost, PDF store permissions and three dedicated PM2 workers under the correct identity. Verify Chromium and the worker storage paths. Leave AI, payments and scheduled feeds disabled until configured and approved. These workflows leave service credentials and existing worker configuration in place.

## Release

Verify the production schema against V001–V007, including existing payment and password reset columns and indexes. Apply only reviewed migrations through the authorized database process after verified backups. The workflows do not execute migrations or change RabbitMQ, PM2 or MySQL.

Dispatch REST from master after confirming backups, migrations and readiness. The workflow backs up and hashes the current WAR, restarts only the configured service, checks its local health and restores the previous WAR if health fails. Verify the dedicated workers and candidate journey with an approved account before dispatching UI from master. UI checks REST health, backs up and hashes the existing UI files, copies the build without deleting existing files and restores the backup on failure. Confirm landing page and public URL after deployment.

For manual rollback, stop the dedicated REST service, restore the recorded previous WAR and start the service. Restore the recorded UI backup to the scoped application directory. Verify health and preserve database writes and purchased PDFs. Database restore requires a separate reconciliation plan.

## Manual release without MySQL backup verification

For a release whose operator explicitly accepts the loss of database rollback,
set `skip_mysql_backup=true` on a manual master dispatch. The REST approval SHA
must match the exact dispatched commit. Leave `approved_mysql_restore_exception`
false. This skips SQL archive and restore verification only. PDF backup
verification, service identity checks, WAR backup and rollback, and health
checks still run. Automatic releases cannot use this option. A database restore
cannot be provided by the WAR rollback. Review schema compatibility before
using this option. The UI can be dispatched separately after REST health is
verified when the UI coordination secret is unavailable.

## Protected service separation evidence

If the runner cannot read a HURECOM NSSM configuration, the deployment requires
an administrator-generated separation record. The runner receives read-only
access to the record under `C:\Program Files\MakeProfiles-ReleaseEvidence`.
The record contains service names, artifact paths and fingerprints, never NSSM
arguments or credentials. It is bound to the host, release SHA, live WAR hash
and HURECOM process state and expires after 60 minutes.

After reviewing the merged release, use elevated 64-bit PowerShell on
VMI3272481 from a trusted, administrator-controlled checkout of that exact
commit. Do not execute scripts as administrator from a runner-writable
workspace. Run:

```powershell
.\scripts\New-MakeProfilesSeparationEvidence.ps1 -ReleaseCommit <full-master-sha>
```

The generator fails if any HURECOM artifact or running Java process cannot be
verified. It does not modify HURECOM services or registry permissions. Dispatch
the approved REST release before expiry. Regenerate the record after a service
restart or live WAR change. Investigate any unresolved service before release.
