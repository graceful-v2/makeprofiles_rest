# Automatic release

Both repositories run CI on pull requests and pushes to master. Production coordination starts on a REST master push when explicitly enabled. UI-only changes can be released with the existing manual UI workflow after verifying REST, or by manually dispatching the REST workflow and then the UI workflow.

Configure repository variables in the REST repository before merging an approved release

- MP_AUTO_RELEASE = true
- MP_APPROVED_REST_SHA = full approved REST commit
- MP_APPROVED_UI_SHA = full approved UI master commit

Configure the same approved SHA variables in the UI production environment. Repository-level variables are required for the REST job condition because environment variables are unavailable when GitHub evaluates job conditions.

Keep the existing production environment reviewers and all existing deployment variables. Configure MP_UI_DISPATCH_TOKEN in the REST makeprofiles-production environment using a fine-grained token limited to the UI repository with Actions read/write. The coordinator dispatches UI only after the REST deployment script succeeds and waits for the UI result. UI checks its actual commit against the approved SHA before deployment.

Backup freshness, release binding, service identity, hashes and rollback remain enforced by the existing scripts. The optional MP_APPROVED_MYSQL_RESTORE_EXCEPTION variable only requests the existing release-bound exception check. Set it only with documented approval and matching manifest. Expired evidence blocks deployment. Never reuse an approval for another commit.

Manual dispatch remains available with the existing readiness inputs. The REST manual workflow deploys REST only. Dispatch UI after verification. For a failed coordinated UI release, inspect its run and rollback state first, rerun its failed jobs as appropriate, then rerun the failed coordination job. Avoid rerunning all jobs after REST has deployed. Successful coordinated runs for the same REST SHA are skipped on repeat push runs.

No production deployment is triggered by pull requests. Leave MP_AUTO_RELEASE unset until the environment and release approvals are configured.

