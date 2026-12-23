# Query Vault for ADT

An Eclipse plug-in for ABAP Development Tools that adds a searchable library of parameterized ABAP SQL queries. You can run them on several SAP systems at once, see the results in tabs, and export each run as one XML file. A batch can also read the source code of classes, CDS views, function groups and more. It doesn't install anything in SAP: it uses the same backend service as the ADT SQL console, through each ABAP project's existing logon.

- **Update site (Eclipse):** `https://reda-akherfi.github.io/queryvault/`
- **Using it:** see [USER_GUIDE.md](USER_GUIDE.md)
- **What changed:** see [CHANGELOG.md](CHANGELOG.md)
- **Instruction for Claude (quick mode):** [CLAUDE_INSTRUCTIONS.md](CLAUDE_INSTRUCTIONS.md)

---

## How the repository is organised

| Folder | What it is |
|---|---|
| `com.queryvault.adt/` | The plug-in, with all the code (`src/…`), `plugin.xml` (views, shortcut) and `META-INF/MANIFEST.MF` |
| `com.queryvault.adt.feature/` | The installable package that wraps the plug-in (`feature.xml`) |
| `com.queryvault.site/` | The update site definition (`category.xml`) |
| `pom.xml` (+ one per folder) | The Maven/Tycho build, which builds all three without Eclipse |
| `.github/workflows/build.yml` | Runs the build on every push to `main` and publishes the update site to GitHub Pages |

### Code map (`com.queryvault.adt/src/com/queryvault/adt/`)

| Package | Classes |
|---|---|
| `adt` | `AdtBridge`: system discovery, logon and queries (`POST /sap/bc/adt/datapreview/freestyle`). `AdtSource`: reads source code (`GET …/source/main`). `AdtSystem`: one ABAP project |
| `model` | `QuickBatch` (parses pasted `#qv` batches), `Chain` (`{{@Query.COLUMN}}` references between queries), `SavedQuery`, `QueryLibrary` (reads and writes `queries.xml`), `Params` (`{{placeholder}}` handling), `StateStore`, `VaultFiles`, `StarterQueries` |
| `code` | `CodeRequest` (parses a `#qv code` block), `CodeResolver` (wildcards, transports and packages to objects), `CodeFetcher` (reads all parts of an object), `CodeWriter` (`ALL_CODE.txt` and the individual files), `CodeRunner`, `CodeType`, `CodeObject`, `CodeResult` |
| `result` | `QueryResult`, `ResultParser` (ADT XML to rows), `ResultWriter` (XML and text export) |
| `ui` | `QueryVaultView`, `ResultsView`, `QueryEditDialog`, `ParamDialog`, `RunCoordinator` (turns history or quick runs into tasks per system, runs them as background jobs), `Desktop`, `OpenVaultHandler` |

---

## Development cycle

1. Edit the code: in VS Code, or in the browser by pressing `.` on the GitHub repository page.
2. Commit and push to `main`.
3. Under **Actions** on GitHub, wait for the green check (about 2–3 minutes).
4. In your ADT Eclipse, go to **Help > Install New Software…**, select the *Query Vault* site, untick *Contact all update sites…*, and install the update. Restart.

You don't need to edit version numbers. Every build is stamped `2.1.1.vYYYYMMDD-HHMM`, which is always newer than the last one.

**To make a release**, change `2.1.1` in `pom.xml` (all four, as `-SNAPSHOT`), `MANIFEST.MF` and `feature.xml` (as `.qualifier`), and add a section to `CHANGELOG.md`. The first build of a new version on `main` creates the GitHub release with those notes and an installable zip.

**To check a bigger change first**, push it to a branch called `release/…`: GitHub builds it, but the update site stays as it is until you merge into `main`.

### Notes for VS Code
- The extension *Extension Pack for Java* gives syntax highlighting and navigation.
- VS Code may underline the `org.eclipse.*` imports in red, because it doesn't know Eclipse's plug-in libraries. That's cosmetic. The real compile happens on GitHub, and a failed build shows up as a red ✗ under **Actions** with the exact error.

### If a build fails
Open **Actions**, click the failed run, then the **build** job, and expand the red step. Errors are shown with the file name and line number.
