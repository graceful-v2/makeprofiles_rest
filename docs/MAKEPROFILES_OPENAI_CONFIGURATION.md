# MakeProfiles OpenAI configuration

| Feature | API key source | Model | Output limit |
|---|---|---|---|
| Career writing, summaries, cover letters, interview practice and career assistant | MakeProfilesProd startup environment, `MAKEPROFILES_CAREER_AI_KEY` | `MAKEPROFILES_CAREER_AI_MODEL`, default `gpt-6-luna` | `max_completion_tokens: 700` in `CareerToolsController.java` |
| PDF and DOCX import and legacy resume extraction | `make_profile.environment_config`, row with `environment_key='OPEN_AI'` | `gpt-4o-mini` in `ResumeDetailsAiServiceImpl.java` | No explicit output limit in `ChatCompletionRequest.java` |
| Legacy resume writing and content suggestions | Same database key | `gpt-4o-mini` in `MakeProfileOpenAiServiceImpl.java` and `GetResumeContentFromAiServiceImpl.java` | No explicit output limit in the shared request DTO |
| Legacy candidate job scoring | Same database key | `gpt-4o-mini` in `CandidateJobScoreServiceimpl.java` | No explicit output limit in the shared request DTO |

`EnvironmentRepository.getEnvironmentValueByKey` reads the legacy value. `EnvironmentConfigService` loads it on Spring’s application-ready event. The shared HTTP interceptor in `Profilev2restApplication` adds the authorization header. The older commented startup configuration has no effect.

Career writing selects GPT-6 Luna by default with `reasoning_effort: none` to keep the existing 700-token budget focused on visible output. If MakeProfilesProd already sets `MAKEPROFILES_CAREER_AI_MODEL`, update that override to `gpt-6-luna` in the restricted service configuration before restarting.

Update values through the approved MakeProfiles production secret configuration or through an authorized database administrator for the legacy database key. Restart **MakeProfilesProd** after changing either source. The PDF workers render HTML and do not use OpenAI. Verify database key presence using a count that excludes blank values, without selecting the stored value. Verify runtime configuration with a synthetic writing request and a synthetic import. Record the status and operation only. Keep credentials and candidate content out of diagnostic logs. A successful runtime request verifies usable credentials for that path.

For a future consolidation, bind shared Spring configuration properties for the OpenAI key, per-feature model and output token limit. Supply them through the restricted MakeProfilesProd startup configuration. Preserve current models and limits as defaults during migration, then retire the legacy database key once writing, import and job scoring have passed isolated verification. After that initial implementation, operators can change the key or model and restart MakeProfilesProd without rebuilding. The current release keeps the existing configuration.
