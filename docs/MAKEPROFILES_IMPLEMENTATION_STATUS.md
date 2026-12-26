# MakeProfiles redesign implementation status

The MakeProfiles UI and REST changes are on local branches named feature/makeprofiles-complete-redesign. Their bases are the available MakeProfiles master checkouts. The related HURECOM repositories were reference-only. The approved ChatGPT Site preview was inaccessible, so the application workspace follows the written design brief.

| Phase | Status | Delivered and outstanding |
|---|---|---|
| 1. Critical fixes | PARTIALLY COMPLETED | Signed application JWTs, verified Google OIDC principal, bcrypt and legacy login upgrade, password redaction, OTP attempts and expiry, workspace logout revocation, ownership on new APIs and several legacy paths. Complete legacy authorization and credential rotation require follow-up. |
| 2. UI redesign | PARTIALLY COMPLETED | Responsive authenticated workspace and application navigation. Auth screens and legacy mobile/desktop flows still need consolidation. |
| 3. Onboarding | PARTIALLY COMPLETED | Session-scoped guest form and explicit transfer, account entry, saved drafts and returning-user views. Full direct-entry and OAuth browser journeys remain unverified. |
| 4. Resume creation | PARTIALLY COMPLETED | Existing PDF/DOCX extraction with type and size checks, blank or saved-profile drafts, contact details, career stage, education, work history, projects, certifications and achievements. Guided multi-step workflow and all additional sections remain incomplete. |
| 5. AI generation | REQUIRES CONFIGURATION | Structured writing response, consent before applying, field context, per-user daily quota, bounded timeout and editable output. Several writing modes lack complete UI or automated factual verification. |
| 6. Skill discovery | PARTIALLY COMPLETED | Role- and experience-aware skill questions. Structured confirmation, caching and integration into skill chips remain incomplete. |
| 7. Editor | PARTIALLY COMPLETED | Autosave, versions and preview plus typeface, heading color, photo, section order and visibility, and bullet controls in the Accessible design. Profile undo and redo and preview zoom are available. Legacy designs retain their formatting. |
| 8. A4 fit | TESTED | All 174 fixtures across 58 source designs passed Chromium A4 dimension, fit and extraction checks. The deployed active list and broader fixture coverage remain unverified. See [the template matrix](MAKEPROFILES_TEMPLATE_MATRIX.md). |
| 9. Templates | PARTIALLY COMPLETED | Added a text-first design and corrected CodeCraft, Jobready and Officially. Premium metadata and employer-specific compatibility remain open. |
| 10. RabbitMQ and workers | PARTIALLY COMPLETED | Three workers used a disposable PM2 daemon, processed six PDF fixtures and dead-lettered a malformed request. A Spring job passed PDF validation and repeat download. Host supervisor settings, crash recovery and artifact retention remain open. |
| 11. Payment and download | PARTIALLY COMPLETED | Razorpay test-only verification, capture checks, signed webhook and on-demand reconciliation, idempotent credit grant, order history, one-time purchase and repeat download of new versions. Authorized test account round trip, legacy balance reconciliation and complete download history UI remain pending. |
| 12. ATS analysis | PARTIALLY COMPLETED | Completeness and job keyword feedback, summary writing hints, and generated-PDF checks for A4 size, text bounds, identity and contact extraction, and repeated lines. Employer scoring remains unavailable. AI grammar suggestions require an authorized key. |
| 13. Tailoring and cover letters | PARTIALLY COMPLETED | Job-description comparison, duplicate resume workflow, editable cover letters and LinkedIn text. Guided per-job targeting and complete job/resume association pending. |
| 14. Job integration | REQUIRES CONFIGURATION | Scheduled Greenhouse and read-only Apify dataset connectors, fixture mapping, caching, source attribution, expiry and retry on next sync. Other provider connectors remain pending. |
| 15. Job search | PARTIALLY COMPLETED | Keyword/location, results pagination, saved jobs, external URLs, target-role recommendations with reasons. Full filters, related jobs, viewed history and alerts pending. |
| 16. HURECOM | PARTIALLY COMPLETED | Prospective consent remains in place. Owners can view existing HURECOM application history in the workspace. Public publishing, tenant-aware direct application and historical withdrawal remain open. |
| 17. Applications | PARTIALLY COMPLETED | Free external application links and explicit candidate-entered tracking. Direct authenticated employer submission and employer status integration are pending. |
| 18. Career assistant | PARTIALLY COMPLETED | Candidate-context prompts, editable responses and explicitly saved history. Multi-turn conversational context and interactive application actions are pending. |
| 19. Interviews | PARTIALLY COMPLETED | Role-based questions, editable practice responses, feedback and saved notes. Structured interview sessions and job-specific practice tracking are pending. |
| 20. Entitlements | PARTIALLY COMPLETED | Separate configurable entitlement records and a read endpoint. Premium feature enforcement and subscription checkout are inactive. |
| 21. Data and migrations | TESTED | V001–V007 applied to an isolated MySQL 8.0 database with synthetic legacy data. Production schema compatibility and upgrade rehearsals require verification. |
| 22. Performance and quality | PARTIALLY COMPLETED | Debounced autosave and lightweight preview, pagination, cached feed and bounded AI calls. Load and accessibility auditing pending. |
| 23. Automated testing | PARTIALLY COMPLETED | Eleven Java tests with template export enabled, three Node tests, seven native MySQL migrations with four assertions, an integrated Spring/MySQL/RabbitMQ/Playwright smoke under isolated PM2, 174 Chromium render fixtures, and a mocked editor smoke at six viewport widths. Production template membership and full provider integration remain unverified. |

## Continue from this branch

The [isolated Windows DEV setup](MAKEPROFILES_MANUAL_DEV.md) verifies the candidate journey in Chromium against real Angular, Spring Boot, MySQL and three PM2-supervised PDF workers. Registration, PDF purchase, returning login, repeat download and logout passed with synthetic accounts and credits. The provider round trips require approved DEV credentials.

1. Rehearse all migrations against a sanitized copy of the deployed schema, including existing credit duplicates and historic account variants.
2. Verify OAuth, OTP recovery and Razorpay test checkout with approved test accounts.
3. Verify the approved Windows service account and startup settings separately. Add broker outage, duplicate delivery, worker restart and artifact retention tests.
4. Compare the tested list with an authorized deployed template catalog export and extend boundary, locale and visual fixtures.
5. Confirm provider permission and HURECOM tenant contracts before enabling additional feeds or direct apply. Complete the pending screens against those contracts.
