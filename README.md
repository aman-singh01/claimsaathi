# ClaimSaathi

Checks a hospital bill, insurance policy and claim decision against each other, and shows which deductions look wrong and why.

**[Open the live demo](https://claimsaathi-k5fj.onrender.com)** and choose "Check a sample claim". No sign-up. It runs on free hosting that sleeps when nobody visits, so the first page can take a few minutes to appear.

![The sample claim in the live demo: the hospital bill, the result that Rs. 28,500 was probably cut wrongly, the policy clause behind it, and the letter to the insurer](docs/demo.gif)

*Recorded on the live demo with the sample claim. Waiting time is cut out.*

**Status:** working, tested only on invented documents. The public demo has the sample claim, the checks, policy search and the letter; uploads and AI reading need a local run. Accounts, PDF uploads, AI extraction with a local model, background processing and the audit rules work through the API. On the website, anyone can open the sample claim, and people with an account can upload their own, correct what the AI read, see the results, ask questions about the policy and download a letter to the insurer. Scanned PDFs work too. The design is in [PLAN.md](PLAN.md), and the steps to put it online in [DEPLOY.md](DEPLOY.md).

## Architecture

```mermaid
flowchart TD
    web["Website<br/>React, TypeScript"] -->|"REST, live progress"| api["API<br/>Java 21, Spring Boot 4"]
    api --> queue["Job queue<br/>rows in PostgreSQL"]
    queue --> read["1. Read each PDF<br/>PDFBox, Tesseract for scans"]
    read --> index["2. Index policy clauses<br/>embedding model runs in the app"]
    index --> extract["3. Pick out claim details<br/>local model through Ollama, optional"]
    extract --> verify["4. Check them against the page text"]
    verify --> review["5. The user reviews the details"]
    review --> rules["6. Java rules calculate every finding"]
    rules --> letter["7. Letter with fixed wording"]
    index --> db[("PostgreSQL<br/>pgvector")]
    rules --> db
```

The language model is used only in step 3, and in optional plain-word answers about the policy. It never decides a finding or writes the letter. With AI off, the user types the claim details in at step 5. The public demo starts with saved details, so it needs no model.

## Demo claim

A synthetic bill of Rs. 1,64,000 was paid at Rs. 1,02,500. The engine disputes **Rs. 28,500**: the insurer applied a room-rent reduction to medicines, tests and implants, which clause 4.2 of the demo policy protects. The matching PDFs are in [the demo folder](backend/src/main/resources/demo).

## Run

Needs Docker.

```sh
docker compose up --build
curl http://localhost:8080/api/demo/report
```

To run the backend outside Docker (JDK 21 or later), start only the database with `docker compose up -d db`, then run `./mvnw spring-boot:run` in `backend/`.

## Website

`docker compose up --build` serves it at http://localhost:8080. To work on it with live reload, keep that running and, in `frontend/`, run `npm install` and `npm run dev`. Tests: `npm test`.

## AI reading

Optional, free and local: documents are not sent to any outside AI service.

1. Install [Ollama](https://ollama.com) and run `ollama pull qwen3-vl:4b-instruct` (3.3 GB, Apache 2.0).
2. Start the app with `AI_ENABLED=true`. In PowerShell: `$env:AI_ENABLED="true"; docker compose up --build`.

Allow about 4 GB of free memory and several minutes per claim on a laptop without a dedicated GPU. When AI is off, claim details are typed in on the website. The demo always uses saved details.

## API

Send the access token as `Authorization: Bearer <token>`. It lasts 15 minutes; `/api/auth/refresh` issues a new one using an HttpOnly cookie.

| Endpoint | Purpose |
|---|---|
| `POST /api/demo` | Start a private demo without signing up |
| `POST /api/auth/register`, `/login`, `/refresh`, `/logout` | Accounts |
| `GET, POST /api/cases` | List or create cases |
| `GET, DELETE /api/cases/{id}` | View or permanently delete a case |
| `POST /api/cases/{id}/documents` | Upload a PDF as `file`, with `type` of `BILL`, `POLICY` or `DECISION` |
| `GET /api/cases/{id}/documents/{documentId}/file` | The original PDF |
| `GET /api/cases/{id}/documents/{documentId}/pages/{page}/scan` | Words of a scanned page and where they stand |
| `POST /api/cases/{id}/process` | Read the documents in the background |
| `GET /api/cases/{id}/events` | Live progress (server-sent events) |
| `GET, PUT /api/cases/{id}/extraction` | View or save the claim details |
| `POST /api/cases/{id}/audit` | Run the rules |
| `GET /api/cases/{id}/findings` | Results |
| `POST /api/cases/{id}/policy/search` | Policy clauses that match a `question`, with page and exact text |
| `POST /api/cases/{id}/policy/answer` | The same question answered in plain words by the local model |
| `GET, PUT, DELETE /api/cases/{id}/letter` | Draft, save or discard the letter to the insurer |
| `GET /api/cases/{id}/letter/pdf` | The letter as a PDF |

## Test

```sh
cd backend
./mvnw verify
```

Docker must be running: integration tests use a real PostgreSQL. The first build downloads the 23 MB embedding model and checks its hash. The language model is faked, except in one test that needs Ollama and takes minutes: `LIVE_AI=true ./mvnw test -Dtest=LiveModelTest`.

## Security checks

Every push and pull request, and every Monday, GitHub checks:

- the Java code, the website code and the workflows with [CodeQL](https://codeql.github.com)
- every library, including the ones other libraries bring in, against the [OSV](https://osv.dev) list of known problems

Dependabot suggests updates once a week. It waits seven days after a release, because a harmful one is usually noticed within days. The image installs Ubuntu's security fixes too, unless Docker reuses that step from an earlier build.

## Settings

| Variable | Default | Notes |
|---|---|---|
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | Local database | |
| `JWT_SECRET` | Random at each start | Set 32 or more characters when deployed |
| `UPLOADS_ENABLED` | `true` | `false` on the public demo. Also turns off new accounts |
| `SOURCE_URL` | | Link to the code, shown on the website |
| `SECURE_COOKIES` | `true` | |
| `FORWARD_HEADERS` | `none` | Set to `native` behind a trusted proxy |
| `AI_ENABLED` | `false` | Needs Ollama |
| `AI_MODEL`, `OLLAMA_URL` | `qwen3-vl:4b-instruct`, `http://localhost:11434` | |
| `OCR_COMMAND` | `tesseract` | Reads scanned pages. Included in the Docker image; outside it, install Tesseract 5 or leave scans to be typed in |
| `UPLOAD_DIR` | `./data/uploads` | |

## Background jobs

Jobs are rows in PostgreSQL, claimed with `FOR UPDATE SKIP LOCKED`. A job is created in the same transaction as the case change, and its results are saved in the same transaction that marks it done. Workers renew their claim every minute. If one dies, its claim expires after five minutes and another attempt starts, up to three in total. A slow worker that lost its claim cannot save.

## How it decides

The model only reads documents; plain Java rules calculate every finding. Before the rules run, extracted data is checked:

- An amount that is not printed in the document is dropped.
- Charges and deductions must add up to the stated totals.
- For the policy, the model only picks sentence numbers. Quotes, clause numbers and charge types are taken from the text itself.
- Anything unclear becomes a review note for the user.

Each finding is `LIKELY_ISSUE`, `NEEDS_INFO` or `LOOKS_CORRECT`, with its calculation and policy clause. Missing information gives `NEEDS_INFO`, not a guess.

The letter is written from these findings with fixed wording and no language model, so it cannot contain an invented amount or clause. The user's edits are saved, and a letter is marked as outdated when the results behind it change.

## Scanned pages

Pages without text are read with [Tesseract](https://github.com/tesseract-ocr/tesseract) (Apache 2.0). Sideways, upside-down and tilted pages are straightened first, and table rows are rebuilt from the positions of the words. The same positions are used to mark a clause on the scanned page.

A vision model was tried too. On one poor scan of the sample bill both read every amount, but the model took 277 seconds and Tesseract about 6. More important, the checks compare the AI's answers with the page text, so that text should not come from an AI that can make up an amount.

Lines read exactly right, from image-only copies of the three sample PDFs (`FULL_SCANS=true ./mvnw test -Dtest=ScanQualityTest`):

| Scan | Bill | Letter | Policy |
|---|---|---|---|
| 200 dpi | 17 of 17 | 18 of 18 | 66 of 68 |
| 200 dpi, sideways | 16 of 17 | 18 of 18 | 66 of 68 |
| 200 dpi, upside down | 15 of 17 | 18 of 18 | 67 of 68 |
| 150 dpi, blurred, tilted 3 degrees | 17 of 17 | 16 of 18 | 59 of 68 |
| 100 dpi, noisy | 15 of 17 | 17 of 18 | 54 of 68 |

Every amount was found and none was misread, but these are clean printed pages with simulated damage. Real scans have stamps, folds and handwriting, so expect worse. The usual mistakes are a quantity of 1 standing alone in its column and "i" read as "l". Dates and numbers that Tesseract is unsure about are flagged, and every scan carries a reminder to compare the amounts. English print only; photos have to be saved as a PDF first.

## Policy search

The policy is split at its clause numbers. Each clause is stored in PostgreSQL with a vector from [all-MiniLM-L6-v2](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) (Apache 2.0), which runs inside the app, so search works without Ollama. Clauses that contain every searched word come first, then the closest in meaning.

Measured by `SearchQualityTest` on two short synthetic policies, with questions written for this project. Settings were chosen on the first policy only.

| | Tuning policy | Unseen policy |
|---|---|---|
| Right clause first | 30 of 36 | 28 of 32 |
| Right clause in the top 3 | 34 of 36 | 32 of 32 |
| Unanswerable question marked "no clear match" | 5 of 8 | 7 of 8 |
| Answerable question wrongly marked that way | 2 of 36 | 6 of 32 |

Eight of the answerable questions in each set are exact terms such as "TPA", which are easier. Real policies are longer and harder, so expect lower results there.

With `AI_ENABLED=true`, the local model can put the found clauses in plain words. The answer is shown only if it names its clauses and every number in it appears in them. That does not prove the wording is right, so the clause is always shown next to it.

This project gives information, not legal or medical advice. All included documents are synthetic.

## License

[MIT](LICENSE)
