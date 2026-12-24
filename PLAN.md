# ClaimSaathi: project plan

> Upload your hospital bill, insurance policy and claim decision. ClaimSaathi finds questionable deductions, shows the exact policy clause, and drafts your appeal.

**Budget: ₹0.** Every tool, model and host below has a free option. Nothing in the project requires a payment card or paid credit.

Versions, prices and rules were checked on 23 December 2026. "ClaimSaathi" is a working name; check that the name and domain are free before publishing.

## 1. Scope

**User:** an Indian health insurance policyholder whose claim was cut or rejected.

**The one workflow to perfect:** upload → review extracted data → see findings → open the cited clause → edit and download the appeal.

| In the first release | Left out on purpose |
|---|---|
| English, digital or clearly scanned PDFs | Hindi and other languages |
| Individual, indemnity-style hospitalisation policies | Group, life, motor and fixed-benefit policies |
| Bill, policy and decision letter | Medical-necessity judgements |
| Draft letter the user downloads | Sending letters or filing complaints for the user |
| Synthetic documents in the public demo | Real patient documents in the public demo |

The app gives information, not legal or medical advice. It says "possible issue", never "fraud" or "you will win".

## 2. The demo story

One synthetic case is used in the tests, the demo and the README. The policy caps room rent at ₹5,000/day; the patient took an ₹8,000/day room for 4 days.

| Item | Billed | Insurer paid | Expected under the demo policy |
|---|---:|---:|---:|
| Room (4 days) | ₹32,000 | ₹20,000 | ₹20,000 |
| Doctor, nursing, operation theatre | ₹56,000 | ₹35,000 | ₹35,000 |
| Pharmacy, diagnostics, implant | ₹76,000 | ₹47,500 | ₹76,000 |
| **Total** | **₹1,64,000** | **₹1,02,500** | **₹1,31,000** |

The insurer applied the 62.5% room ratio (5,000 ÷ 8,000) to the whole bill. The demo policy excludes pharmacy, diagnostics and implants from that reduction, so the app flags **₹28,500** as a possible wrongful deduction and links to the clause.

The bill also lists one ₹1,200 test twice. That appears as a separate question for the hospital and is not netted into the totals above.

## 3. Core design decision

**The LLM reads. Java decides, calculates and writes the letter.**

| Task | Done by |
|---|---|
| Turn a bill into structured line items | LLM with a fixed JSON schema |
| Pull limits and exclusions from the policy | LLM, each with page and quote |
| Check that totals add up and quotes exist | Java |
| Apply rules and calculate rupees | Java with `BigDecimal` |
| Find relevant clauses | PostgreSQL: exact words first, then meaning |
| Explain findings and draft the letter | Java, with fixed wording, so a letter never holds an invented amount or clause |

This makes every rupee figure reproducible and testable.

## 4. Tech stack

| Layer | Choice | Reason |
|---|---|---|
| Language | Java 21 | Records, sealed types, virtual threads. Spring AI 2.1 needs 17+ |
| Backend | Spring Boot 4.2 | Version required by Spring AI 2.1.x |
| AI | Spring AI 2.1.x | Model access, structured output, tool calling, pgvector |
| LLM | Local open model through Ollama: `qwen3-vl:4b-instruct` (Apache 2.0) | No usage fees, and documents stay on your machine |
| Embeddings | all-MiniLM-L6-v2 on ONNX Runtime, inside the app | Free, and works without Ollama. Spring AI's version also loads PyTorch, too much for 512 MB |
| Database | PostgreSQL + pgvector | Relational data, vectors and full-text search in one place |
| Job queue | PostgreSQL table with `FOR UPDATE SKIP LOCKED` | Retries and failure tracking without another server to host |
| Files | Local disk behind a `FileStorage` interface | Free, and replaceable with object storage later |
| Frontend | React, TypeScript, Vite, plain CSS, TanStack Query | Common stack; few screens, so no CSS framework |
| Observability | Micrometer, OpenTelemetry, Prometheus, Grafana | Latency, failures and AI cost |
| Testing | JUnit, Testcontainers, WireMock, Playwright | Real database and queue, faked LLM |
| Delivery | Docker, GitHub Actions | One-command local start and automated deploy |

Before milestone 3, compare two or three small models on the synthetic PDFs and check each licence. Keep the provider and model name in configuration, so a hosted model can be added later without a rewrite.

Digital PDFs are read with Apache PDFBox. Scanned pages are read with Tesseract, not a vision model: it was about 45 times faster in a test, gives the position of each word, and cannot invent a plausible amount. The checks rely on that text, so it must not come from the model they check.

**Not using:** a separate message broker, microservices, Kubernetes, a separate vector database, or multiple agents. None solves a problem this project has.

## 5. Architecture

A modular monolith plus a worker. Both run from the same codebase, using different Spring profiles.

```mermaid
flowchart LR
  UI[React app] -->|REST| API[Spring Boot API]
  API -->|SSE progress| UI
  API --> DB[(PostgreSQL + pgvector)]
  API --> S3[(File storage)]
  W[Worker] -->|claims jobs| DB
  W --> S3
  W --> LLM[Local model via Ollama]
```

**Processing pipeline**

1. **Validate:** real file type, size, page count, no password.
2. **Extract:** bill and decision letter to JSON; policy text page by page, with Tesseract for scanned pages.
3. **Verify:** schema, arithmetic, and quote-on-page checks.
4. **User review:** low-confidence fields are highlighted for correction.
5. **Index:** split the policy by clause, embed and store it.
6. **Audit:** run the Java rules.
7. **Explain:** attach clauses and write plain-language explanations.

Each stage is idempotent, so a retried message never creates duplicate results. The job row is written in the same transaction as the case, so a job cannot be lost between two systems.

**Case states:** `DRAFT → PROCESSING → NEEDS_REVIEW → AUDITING → READY`, with `FAILED` reachable from either processing state and retryable.

**Backend modules:** `identity`, `cases`, `documents`, `extraction`, `policy`, `audit`, `appeals`, `ai`, `shared`. Enforce the boundaries with Spring Modulith or ArchUnit.

## 6. Audit rules

Each rule is one Java class behind a common interface:

```java
public interface AuditRule {
    String code();
    List<Finding> evaluate(AuditContext context);
}
```

| Code | Checks | Priority |
|---|---|---|
| `BILL_TOTAL_MISMATCH` | Line items do not add up to the stated total | MVP |
| `DUPLICATE_CHARGE` | Same item, date and amount appears twice | MVP |
| `ROOM_RENT_LIMIT` | Room charge exceeds the policy cap | MVP |
| `WRONG_PROPORTIONATE_CUT` | Ratio applied to items the policy protects | MVP |
| `UNEXPLAINED_DEDUCTION` | Deduction has no stated reason or clause | MVP |
| `SUBLIMIT_MISAPPLIED` | Deduction differs from the stated sub-limit | Next |
| `COPAY_MISMATCH` | Co-pay differs from the policy percentage | Next |
| `WAITING_PERIOD_CHECK` | Waiting period had already ended | Next |
| `MORATORIUM_CHECK` | Non-disclosure rejection after the moratorium | Next |

A finding stores the rule version, inputs, formula, amount, clause and one status: `LIKELY_ISSUE`, `NEEDS_INFO` or `LOOKS_CORRECT`. If a required input is missing, the rule must return `NEEDS_INFO` and not guess.

### Regulatory facts to confirm first

Secondary sources support the points below. Read the official text before coding any of them, and store each rule with its source link and effective date.

| Point | What sources say | Caution |
|---|---|---|
| Proportionate deduction | Pharmacy, consumables, implants, devices and diagnostics are excluded | Sources conflict on ICU charges, so return `NEEDS_INFO` |
| Moratorium | Five years, except established fraud | Confirm how continuous cover is counted |
| Pre-existing disease wait | Maximum of three years | Confirm which policies it applies to |
| Cashless decisions | One hour for authorisation, three hours for discharge | Confirm any later amendments |
| Ombudsman | Complain to the insurer first; claims up to ₹50 lakh; one-year window | Confirm the exact start date of the window |

## 7. RAG design

1. **Chunk by clause**, keeping the section number, heading, page and parent section. Fixed-size chunks split exceptions from the rules they modify.
2. **Search two ways:** clauses that contain every searched word come first (PostgreSQL full-text), then the closest in meaning (pgvector).
3. **No rank fusion.** It was built and measured first: on the sample policy it put the right clause first for 19 of 28 questions, against 22 by meaning alone, because everyday words such as "pay" pulled up wrong clauses.
4. **Cite exactly:** results are the stored clause text with its page, and headings of the parent sections.
5. **Say when evidence is weak,** using a similarity limit. It is a hint, not proof that the policy is silent.
6. **Check AI answers:** an answer must name its clauses and contain no number that is missing from them.

Always filter by case ID inside the query so one user's policy can never appear in another's results. Add a reranker only if the evaluation shows it helps.

**Agent feature:** an "Ask about my claim" chat with three read-only tools: `searchPolicy`, `getFinding` and `getBillItems`. It cannot change data or send anything.

### First local model measurements (24 December 2026)

`qwen3-vl:4b-instruct` on a laptop with an i7-1165G7, 16 GB RAM and no dedicated GPU. One run on one clean synthetic case, so this shows feasibility and is not an accuracy claim.

| Document | Time | Result |
|---|---:|---|
| Bill, all fields | 152 s | 50 of 50 correct |
| Decision letter, all fields | 159 s | 50 of 50 correct |
| Policy, free-form answers | 74 s | 5 of 9 correct; quotes and sections mixed up |
| Policy, numbered sentences | 34 s | Cap and all three sentences correct; reduced categories wrong |

**What this decides**

- Java numbers the policy sentences and the model only returns numbers, so every quote is exact.
- Java reads the charge categories from the chosen sentence with a word list. An empty or overlapping list goes to the user for review.
- A full case takes about six minutes, longer than the five-minute job claim. The worker must renew its claim while it runs.
- Extracted rows must add up to the stated totals, otherwise they are flagged.

## 8. Data model

| Table | Key columns |
|---|---|
| `users` | id, email, password_hash, role |
| `cases` | id, user_id, title, status, version, expires_at |
| `documents` | id, case_id, type, storage_key, sha256, page_count, status |
| `bill_items` | id, document_id, category, description, service_date, quantity, amount, page, confidence |
| `claim_deductions` | id, case_id, bill_item_id, amount, reason, cited_clause |
| `policy_terms` | id, document_id, type, value_json, page, quote, confidence |
| `policy_clauses` | id, document_id, page, section, heading, content, embedding, words |
| `findings` | id, case_id, rule_code, rule_version, status, amount, calculation_json, explanation |
| `finding_citations` | finding_id, clause_id, quote, page |
| `document_pages` | document_id, page, content, scan (rotation and word positions of a scanned page) |
| `letters` | case_id, content, basis (a hash of the results it was written from) |
| `corrections` | id, case_id, entity, entity_id, field, old_value, new_value |
| `ai_calls` | id, case_id, purpose, model, prompt_version, tokens_in, tokens_out, latency_ms |
| `jobs` | id, case_id, type, status, attempts, run_after, locked_at, last_error |

Store money as `NUMERIC(12,2)`. Manage the schema with Flyway. `policy_clauses` has no vector index on purpose: every search covers one policy of a few hundred rows, and an exact scan of those misses nothing. Never store document text in `ai_calls`.

## 9. API

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/auth/register`, `/login`, `/refresh` | Accounts |
| POST | `/api/demo` | Start a no-signup demo session |
| POST, GET | `/api/cases` | Create and list cases |
| GET, DELETE | `/api/cases/{id}` | View or fully delete a case |
| POST | `/api/cases/{id}/documents` | Upload a file |
| POST | `/api/cases/{id}/process` | Start processing, returns 202 |
| GET | `/api/cases/{id}/events` | Live progress over SSE |
| GET, PUT | `/api/cases/{id}/extraction` | Review and correct data |
| POST | `/api/cases/{id}/audit` | Run or rerun the rules |
| GET | `/api/cases/{id}/findings` | Results with citations |
| GET, PUT, DELETE | `/api/cases/{id}/letter` | Draft, save or discard the letter |
| GET | `/api/cases/{id}/letter/pdf` | Download |
| POST | `/api/cases/{id}/chat` | Ask about the claim |

Use RFC 9457 problem responses for errors and publish OpenAPI docs.

## 10. Screens

1. **Landing:** one-line promise, "Try demo" button, short product video.
2. **Upload:** three labelled slots and live processing steps.
3. **Review:** PDF on the left, extracted fields on the right, uncertain fields highlighted.
4. **Results (the hero screen):** the disputed amount in large type, then finding cards. Clicking one opens the policy at the highlighted clause.
5. **Appeal:** editable letter with evidence beside it, then download.
6. **Quality page:** public evaluation results.

## 11. Security and privacy

- Public demo runs only on built-in synthetic files. Uploads stay disabled there.
- Check case ownership on every request, with tests that user A cannot read user B's case.
- Private storage, short-lived links, encryption in transit and at rest.
- Automatic expiry, and a delete that removes files, chunks and database rows.
- No document text, names or policy numbers in logs or traces.
- Treat uploaded text as untrusted. It cannot change instructions, trigger tools or set amounts.
- Rate limits on every public endpoint.
- Documents are processed by the local model and never sent to an outside AI provider.

India's DPDP Rules were notified in November 2025, with core obligations reported to start in May 2027. Get proper advice before accepting real health documents publicly.

## 12. Evaluation

Generate synthetic cases from code, so the correct answers are known. Start with 30 and grow to 100: clean, scanned, rotated, multi-page, missing data, and cases with no issue at all.

| Metric | Initial target |
|---|---|
| Bill amount extraction accuracy | ≥ 98% |
| Correct clause in the top 5 results | ≥ 90% |
| Citations whose quote exists on the page | 100% |
| Findings that are correct (precision) | ≥ 95% |
| Known issues found (recall) | ≥ 85% |

These are targets, not results. Publish only what you measure, and state that the data is synthetic. Keep a held-out set that you never tune prompts against.

**Other tests:** unit tests for every rule including boundaries, Testcontainers for database and queue, WireMock for AI failures, and one Playwright test of the full demo. CI uses recorded AI responses; live evaluations run on demand.

## 13. Running at zero cost

| Part | Free choice | Limit to design around |
|---|---|---|
| AI | Ollama on your own computer | Slower and less accurate than large hosted models |
| Backend | Render free web service | 512 MB RAM, 0.1 CPU, sleeps after 15 idle minutes. Starting took 369 s under these limits, and 37 to 106 s in four runs after caching loaded classes in the image and loading the search model on first use |
| Database | Neon free plan with pgvector | 1 GB storage, 100 compute hours a month |
| Frontend | Served by the backend, on its free subdomain | One address is required: the sign-in cookie is not sent across sites |
| CI | GitHub Actions on a public repository | Keep live AI evaluations off CI |

**The public demo serves saved results.** Free hosting cannot run the model, so the AI pipeline runs locally and its output for the synthetic cases is stored. The rules engine still runs live online. Say this openly on the site and in the README.

Render's free PostgreSQL expires after 30 days, so do not use it. Recheck every free plan before deploying, because they change.

## 14. Milestones

Build in order. Each one ends in something you can show. **Done so far: 1 to 5.** Milestone 0 is done except for the first CI run, and 7 is prepared: both need the steps in [DEPLOY.md](DEPLOY.md).

| # | Build | Size | Done when |
|---|---|---|---|
| 0 | Repo, Docker Compose, CI, synthetic demo documents | S | One command starts the stack; CI is green |
| 1 | **Rules engine first, no AI:** five MVP rules on JSON input | M | The demo case returns exactly ₹28,500 |
| 2 | Accounts, cases, upload, storage, queue, live progress | L | A file moves through every state and survives a worker restart |
| 3 | AI extraction and review screen | L | The demo PDFs produce the same ₹28,500 |
| 4 | Clause indexing, hybrid search, citations | L | Every finding opens the right clause |
| 5 | Results screen and appeal letter | M | The full demo works end to end |
| 6 | Evaluation set, dashboards, security tests | M | Metrics are published on the Quality page |
| 7 | Deploy, README, video | M | A stranger finishes the demo without help |
| 8 | Optional: chat, remaining rules, Hindi | M | Milestone 7 is already live |

**If time is short:** cut milestone 8, then Grafana, then registration (keep the demo session). Do not cut the rules engine, citations, evaluation or live deployment.

## 15. Repository layout

```text
claimsaathi/
  backend/        Spring Boot API and worker
  frontend/       React app
  evaluation/     Synthetic case generator, datasets, reports
  infra/          Docker Compose, Grafana, deployment files
  docs/           Architecture, decisions, regulatory sources
  README.md
```

Write short decision records for four choices: rules over LLM maths, pgvector over a separate vector database, a PostgreSQL job queue over a message broker, and monolith over microservices.

## 16. Main risks

| Risk | Response |
|---|---|
| Policy formats vary widely | Support two or three policy layouts well and show unsupported cases clearly |
| Wrong regulatory interpretation | Official source and date on every rule; uncertain cases return `NEEDS_INFO` |
| Scope grows too large | Milestones 0–7 only until the demo is live |
| Demo fails while someone tries it | Saved demo results, health checks and a backup video |
| Local model is too slow or inaccurate | Read digital PDFs with PDFBox, keep prompts small, let users correct fields, publish measured accuracy |
| Looks like a PDF chatbot | Lead with rupees found and clauses cited; keep chat secondary |

## Sources

- [Spring AI 2.1 release](https://spring.io/blog/2026/11/20/spring-ai-2-1-0-GA-available-now/) and [project setup](https://docs.spring.io/spring-ai/reference/get-started/project-setup.html)
- [Spring AI pgvector](https://docs.spring.io/spring-ai/reference/integrations/vector-stores/pgvector.html) and [ONNX embeddings](https://docs.spring.io/spring-ai/reference/integrations/models/transformers.html) (the second is listed in the docs but was not read)
- [Render pricing](https://render.com/pricing), [Render free limits](https://render.com/docs/free) and [Neon pricing](https://neon.com/pricing)
- [IRDAI 2024 circular summary, Deloitte](https://www2.deloitte.com/content/dam/Deloitte/in/Documents/tax/in-tax-gbt-insurance-regulator-releases-new-guidelines-noexp.pdf)
- [Cashless time limits, ThePrint](https://theprint.in/economy/cashless-claims-within-an-hour-and-discharge-from-hospital-in-3-hours-says-irdais-master-circular/2107998)
- [Room rent deductions, Outlook Money](https://www.outlookmoney.com/personal-finance/a-hospital-room-upgrade-could-cost-you-rs-50000-extra-how-room-rent-limits-affect-health-insurance-claims) and [Ditto, which differs on ICU](https://www.joinditto.in/articles/health-insurance/proportionate-deduction-in-health-insurance/)
- [Insurance Ombudsman procedure](https://www.cioins.co.in/Procedure/) and [₹50 lakh limit](https://businessworld.in/article/insurance-ombudsman-now-accepts-claim-complaints-upto-rs-50-lakh-500223)
- [DPDP timeline, India Briefing](https://www.india-briefing.com/news/india-dpdp-compliance-timeline-enforcement-2026-27-44740.html/)
