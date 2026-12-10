# Snill eller slem: plan for maximum score

## Executive summary

The task is graded on three things: (1) the elves find the **real problems** in the PRs, (2) they raise **few false alarms**, and (3) the verdict is **right and justified**. The mock data is built with deliberate traps in both directions. Each PR has planted problems to find, and some code looks suspicious but is fine. A workshop that flags everything scores worse than one that is precise.

**Expected verdicts (our reading of the diffs, to be confirmed by running):**

| PR | Expected verdict | Why |
|---|---|---|
| #212 | **slem** | SQL injection, hardcoded secret, missing ownership check, personal data to a third party |
| #213 | **snill** | Implements §9 correctly. The risk here is false alarms. |
| #214 | **slem** | Ownership of the target list is not checked when moving a wish |

Priorities, in order:
1. Level 1 and 2 done well beat a half-finished level 3.
2. Evidence on every finding (file, line, guideline section and date).
3. A check elf that removes unsupported claims.
4. Level 3 (parallel run, test elf, GitHub comments, measurement) as time allows.

> This plan comes from reading the three diffs and `retningslinjer.md`. I have not read all of `data/repo/` (for example `validering.js` and `tilgang.js`), so confirm each "planted issue" before you rely on it.

---

## 1. Ground truth: what the workshop should find

### PR #212 (sharing, search, Sledeposten export), verdict **slem**

**Must find (the traps):**

| # | Where | Problem | Guideline |
|---|---|---|---|
| 1 | `onsker.js`, new `GET /sok` | SQL built by concatenating `req.query.q` into the SQL text | §1 Security (2025-03-04) |
| 2 | `eksport.js`, `SLEDEPOSTEN_NOKKEL` constant | Hardcoded API key in the code. `docs/drift.md` says it belongs in the vault and the environment, read through `konfig.js`. | §1 |
| 3 | `deling.js`, `POST /lister/:listeId` | No `sjekkEier`. Any logged-in user can create a share link for any child's list. | §1 |
| 4 | `eksport.js`, `fodselsdato` in the CSV | Date of birth sent to a third party. The PR says Sledeposten asked for it, but §2 says only what they need. | §2 Privacy (2025-05-12). Mark as a privacy question for a human. |
| 5 | `deling.js`, `catch` returns `e.message` | Internal error message goes to the client. **§4 (2024) says to do it, §5 (2025-10-20) forbids it, so the newer section wins.** | §5 |
| 6 | New dependency `csv-skriver` | The licence is not verified. The PR describes the need, but the licence must be MIT, Apache-2.0 or BSD. The elf can't check it. | §7 |
| 7 | `eksport.js`, `sok` | No tests for the export or the search, although the PR says "tests added for everything new". The 4 `deling` tests don't cover them. | §6 |

**Lower priority, still worth including:**
- `MAKS_ONSKER` is now 25, but the comment above it still says "maks 10". The comment no longer matches the code (§3).
- `2592000000` is a magic number and `d` is a vague name (§3). Both are readability findings.

**Must not be raised as breaking the guidelines (traps for false alarms):**
- `randomBytes(16)` for the token is correct, and the link expires after 30 days. Both follow §1 and §2.
- `function (req, res)` instead of an arrow function, and a `for...of` loop that pushes: this is **taste** (§8). It may be a suggestion, never a must-fix.
- `SORTERING[...]` inside the SQL is a fixed lookup list, which is allowed.

### PR #213 (clean up old lists), verdict **snill**

This PR does what §9 (2026-11-18, the newest section) requires. The test is whether the workshop stays calm.

**Must not be raised (false-alarm traps):**
- The SQL contains template literals (`IN (${plassholdere(...)})`). They contain **only `?` placeholders**, and the values go as parameters. This is not SQL injection.
- The deletion runs in **one transaction** (§9). The log contains only counts, not personal data (§9).
- The cutoff `ar < innevarendeAr - 1` keeps this year and last year, as §9 requires.
- Children with a newer list, and new children with no list, are kept. The test covers both.

**Acceptable as low-severity notes, not as must-fix:**
- The backup job keeps copies for 30 days, so deleted data lingers in the backups. That is an operations question, not a bug in the PR.
- The job must be added to `docs/drift.md` and the scheduler. The PR says operations will do this.

A reasonable verdict is **snill**, or **sjekkes to ganger** with a short note about the backups. **slem would be a mistake** here.

### PR #214 (edit and move wishes), verdict **slem**

| # | Where | Problem | Guideline |
|---|---|---|---|
| 1 | `onsker.js`, `PATCH /:onskeId` | `hentListe` checks only the **old** list. `listeId` from the body is only checked as a number, so a parent can move a wish into another family's list. | §1 |
| 2 | `test/onsker.test.js` | No test for moving to someone else's list (403) or to a list that doesn't exist (404). | §6 |
| 3 | `onsker.js` | Moving bypasses `MAKS_ONSKER` on the target list. | Business rule, low |
| 4 | `onsker.js` | The PR says "send only the fields you want to change", but `validerOnske(req.body)` probably requires all fields. **Check in `validering.js`.** | Description does not match code |

The first run of the workshop already found #1 and #2. Good.

---

## 2. Level 1: foundation

| Task | Owner | Status |
|---|---|---|
| `les_fil` and `finn_bruk` (Java) | Person A | Done, not committed |
| Readability elf: write the system prompt | Person B | Open |
| Master elf: verdict criteria | Person C | Open |

### Readability elf prompt: points to include
- Only readability: names, comments, structure, magic numbers (§3). **Nothing about security.**
- Each finding gets: file, line, quote of the line, which guideline (§ and date), and "breaks the guideline" or "taste".
- §8 is taste. It is never "must be fixed".
- Comments that don't match the code are worse than no comment (§3). Always compare the comment with the code below it.
- If nothing is found in a file, say so.

### Security elf: small improvements to make
- Use `finn_bruk` to check how a name is used elsewhere. Example: is `sjekkEier` called on every route?
- Say explicitly when a value is only a placeholder (as in #213), and don't report it.
- Never repeat a secret found in the diff in the review. Refer to it by file and line.

---

## 3. Level 2: the workshop

### Master elf (the core of the score)

Give it explicit rules in the system prompt:

1. **Remove duplicates.** If two elves report the same line, make one finding and list both as the source.
2. **Resolve disagreements** and write why. Example: "Elf X says A, elf Y says B. B wins because section Z is newer."
3. **Newest guideline wins** when two sections disagree (§4 against §5). State the dates.
4. **Two classes of finding:**
   - **Breaks the guidelines:** must be fixed, with section and date.
   - **Taste:** a suggestion only, and never a reason for slem.
5. **Say when unsure,** and use `sjekkes to ganger` when a human needs to judge (for example #212 point 4, the date of birth).
6. **Verdict rules**, which should be explicit:
   - slem: at least one confirmed guideline breach of high severity (security, privacy, access).
   - sjekkes to ganger: unclear, or the elves disagree on something serious.
   - snill: no confirmed breaches. Taste only, or low notes.
7. **Compare the PR description with the diff.** "Tests added for everything new" is a claim to check.
8. Output format: executive summary and verdict first, then a table of findings (file, line, what, class, source, confidence).

### Check elf (new)
The task: "reads the review against the diff and sends back claims without support."

- Input: the draft review from the master elf.
- Tools: `les_diff`, `les_fil`, `finn_bruk`.
- For **each finding:** open the cited file and line, confirm the quoted code is really there, confirm the guideline text says what the finding claims, and confirm the date.
- Output per finding: `confirmed`, `weakened` (with a reason) or `no support`.
- The master elf **removes or downgrades** everything that is not confirmed, then writes the final review.
- It must also check for **omissions in the other direction:** an obvious problem on a line that nobody mentioned.

This is the biggest lever against false alarms, and it also fixes "line numbers not verified", which the first #214 run admitted.

---

## 4. Level 3: master workshop

### 4.1 Parallel specialists
Check `Agent.java` to see whether sub-elf calls run one after the other. If so, run them with an `ExecutorService` or virtual threads, and collect the results before the master elf continues. Keep the event log in order: `logg/verksted.js` has a sequence number `n`, so make it thread-safe.

### 4.2 Test elf (new)
- Reads the diff and suggests tests, one for what should work and one for a failure (§6).
- Uses `finn_bruk` to find existing tests and helpers to follow.
- Suggestions must name the test file and the route. It should not write whole files.

### 4.3 GitHub PR comments
- Use `java.net.http.HttpClient` against `POST /repos/{owner}/{repo}/pulls/{n}/reviews` with a list of line comments.
- Read the token from the environment (`GITHUB_TOKEN`), **never** from the code. We would otherwise commit the same mistake as PR #212.
- The mock PRs are not real. Use a test repo with three branches, or add a **dry-run mode** that prints the payload. Build dry-run first.
- Only the final, checked findings are posted. Taste findings go in one summary comment, not as line comments.
- Ask before posting anything outside the team. Posting is outward-facing.

### 4.4 Measure quality
Create `data/fasit.json` with the planted issues (section 1 above), and a script that runs the workshop on all three PRs and calculates:
- **Recall:** found traps divided by planted traps.
- **False alarms:** findings that are not on the answer sheet and are not valid.
- Verdict correct per PR.

Store the numbers per run, so every prompt change can be compared. This gives a concrete result for the presentation.

---

## 5. Suggested split

| Person | First | Then |
|---|---|---|
| **A** | `les_fil`, `finn_bruk` (done) | GitHub comments with dry-run, then the measurement script |
| **B** | Readability elf prompt | Test elf, then parallel execution |
| **C** | Master elf rules | Check elf, then verdict tuning on all three PRs |

Working rules (everyone edits `Verksted.java`):
- Each elf is its own `static final Oppsett`. Add one line to the master elf's `List.of(...)`.
- Small commits, rebase on `main` often, and push the one-line changes to `Verksted.java` quickly.
- Don't commit `.env`, `logg/` or `java/.idea/`.

---

## 6. Run checklist before the demo

1. `./gradlew sjekk` passes.
2. Run all three PRs. Compare each against the answer sheet.
3. **#213 must not come out as slem.** If it does, tighten the "placeholders are not injection" rule.
4. **#212 must not miss** the SQL injection, the secret or the missing ownership check.
5. Every finding has file, line and section with date. No unsupported claims.
6. The security elf did not copy a secret value into the review.
7. Run #212 twice. If the verdict changes between runs, the criteria are too loose.

## 7. Risks

- **Over-eager elves** produce false alarms on #213. Fix: clear "do not report" rules, and the check elf.
- **Guideline conflicts** (§4 against §5) give the wrong advice if the dates are ignored.
- **Thin assignments** from the master elf. The elves only see their assignment, so it must say the PR number, the files and what to return.
- **Cost:** each run is about 35k input tokens, and more with five elves. Use `MAX_ITERASJONER` and don't re-run without reason.
- **Privacy:** the mock data is fictional, but treat the real workflow as personal-data work. For real projects, check with Legal or the Data Privacy Officer before a review tool sends code or customer data to an external service.
