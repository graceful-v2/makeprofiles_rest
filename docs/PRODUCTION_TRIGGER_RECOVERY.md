# Production release trigger

Run 52558574728 skipped because the repository-level MP_AUTO_RELEASE and MP_APPROVED_REST_SHA did not match the job condition. The UI SHA was also missing at repository level. Environment variables are only available after selecting an environment.

The gate now evaluates the variables in makeprofiles-production. Configure MP_AUTO_RELEASE=true and the full MP_APPROVED_REST_SHA and MP_APPROVED_UI_SHA there after approval. Set both approved SHA variables in the UI production environment too. The REST environment needs MP_UI_DISPATCH_TOKEN with Actions read/write access to the UI repository. Configure the token through GitHub Secrets.

After merging this fix, approve the actual new REST master SHA. The previous SHA will no longer be master. Verify the current manifest freshness and release binding before deployment. Keep the existing deployment protections and rollback artifacts.

For a manual coordinator run, select master, set readiness_verified and coordinate_ui to true, and supply the existing approved_mysql_restore_exception option only when the manifest contains the matching approved exception. The coordinator uses the approved UI SHA from the REST environment. The manual run requires the same UI token and approval variables.

Run 52558574728 cannot be relied on to reevaluate its skipped jobs after changing configuration. Dispatch the coordinator explicitly from master after readiness is verified. Inspect live versions before retrying a partially completed release.

