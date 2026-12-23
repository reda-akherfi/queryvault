# Query Vault for Eclipse ADT

A searchable library of parameterized ABAP SQL queries inside Eclipse, and a quick way to run a batch of queries and read source code. You can run one query or several at once on any of your ABAP projects (ACA/900, DEV/100, DEV/110, SBX/100, QUAL/100 …), see every result in tabs, and get a single XML file per run that's ready to upload.

Nothing is installed or configured in SAP. The plug-in reuses each ADT project's existing connection and logon, and sends your SQL to the same backend service the ADT SQL console uses. It has the same read-only behaviour and the same authorizations. All files stay in `%USERPROFILE%\QueryVault`.

---

## 1. Install

1. In Eclipse (with ADT), go to **Help > Install New Software… > Add…**. Use Name `Query Vault` and Location `https://reda-akherfi.github.io/queryvault/`.
2. Untick **Contact all update sites during install to find required software**.
3. Tick **Query Vault for ADT**, then click Next and Finish. If it warns about unsigned content, choose **Install anyway**. Restart when asked.
4. Go to **Window > Show View > Other… > Query Vault** and open both *Query Vault* and *Query Vault Results*.
   Keyboard: **Ctrl+Alt+Q, Q** jumps to the search box (see *Keyboard shortcuts* below).

**To update:** do the same steps with the `Query Vault` site selected; the new version shows up as an update. Don't use *Help > Check for Updates*: it checks every site, not just this one.
**Going back to an older version:** download `queryvault-<version>.zip` from the [releases](https://github.com/reda-akherfi/queryvault/releases). Uninstall Query Vault (see below) and restart, then go to **Help > Install New Software… > Add… > Archive…** and choose the zip. Your saved queries and results stay as they are.
**To remove:** go to **Help > About > Installation Details**, select *Query Vault for ADT* and click **Uninstall**.

---

## 2. Two modes: Quick and History

- **Quick**: run a batch someone gives you (typically Claude), once, exactly as written. The batch says which systems each query runs on.
- **History**: your saved, searchable, reusable queries with parameters (sections 3 and 4).

### Quick mode in practice
1. Copy the code block from the chat.
2. In Eclipse, press **Ctrl+Alt+Q, V** (or click **⚡ Quick run** in the vault).
3. Every query runs on its systems in parallel, and the results open in tabs. When the run finishes, **the path of the run's folder is already on your clipboard** (e.g. `…\results\20261213_091754 - Chaining test\`).
4. In the chat, click the upload button, paste (Ctrl+V) into the *File name* box and press Enter. The dialog jumps to the run folder; double-click `ALL_RESULTS.xml`. If the batch also asked for source code, hold Ctrl and select `ALL_CODE.txt` too.

There are no dialogs in between, unless a system needs a logon or the batch contains `{{placeholders}}`.

### The quick format

```
#qv batch Investigate DEVK901548  systems=DEV/100,DEV/110
#qv query Transport header and tasks
SELECT trkorr, strkorr, as4user, trstatus FROM e070
 WHERE trkorr = 'DEVK901548' OR strkorr = 'DEVK901548'

#qv query Objects in QUAL  systems=QUA/100  rows=2000
SELECT trkorr, object, obj_name FROM e071 WHERE trkorr = 'DEVK901548'
```

| Line | Meaning |
|---|---|
| `#qv batch <title> systems=… rows=…` | Optional. The title names the run folder; `systems=` and `rows=` are defaults for every query |
| `#qv query <name> systems=… rows=…` | Starts a query. Everything up to the next `#qv` line is its SQL |
| `systems=` | `DEV/100` (also `DEV-100`, `DEV_100`), `DEV` (every client of DEV), the ABAP project name, or `*` (all open systems). Several names are separated by commas, with or without spaces: `systems=DEV/100, DEV/110` |
| No `systems=` anywhere | The query runs on the systems ticked under *Run on* |
| `rows=` | The row limit; the default is 500 |
| `#qv code <name> systems=… max=…` | Starts a list of objects whose source code to read; see *Source code in a batch* below |

- Markdown fences (```) are ignored, so copying the code block with them is fine.
- A plain `SELECT` with no `#qv` lines also works; it runs on the ticked systems.
- If the clipboard holds something that isn't a batch, nothing runs.
- If a named system isn't open in your workspace, its tab says so and lists the open ones.
- Every quick run is kept under `results\<date> - <title>\`, together with `batch.qv.txt` (the exact batch you ran). **Ctrl+Alt+Q, L** runs it again.

### Chained queries: using an earlier query's results

A query can use the values of a column returned by an **earlier** query in the same batch:

```
#qv batch Check task classes in QUA  systems=DEV/100
#qv query Task classes
SELECT DISTINCT obj_name FROM e071 WHERE trkorr = 'DEVK901548' AND object = 'CLAS'

#qv query Same classes in QUA  systems=QUA/100
SELECT obj_name, devclass, author FROM tadir
 WHERE pgmid = 'R3TR' AND object = 'CLAS' AND obj_name IN ( {{@Task classes.OBJ_NAME}} )
```

| Reference | Becomes |
|---|---|
| `{{@Query name.COLUMN}}` | The column's distinct values, quoted: `'A', 'B', 'C'` (use inside `IN ( … )`) |
| `{{@Query name.COLUMN:first}}` | Only the first value, quoted: `'A'` (use with `=`) |
| `{{@Query name.COLUMN:raw}}` | Values without quotes: `1, 2, 3` (numbers) |

- A dependent query waits until the query it refers to has finished. Everything else still runs in parallel.
- Values come from the referenced query's result **on the same system** if it ran there; otherwise from every system it ran on. That's how DEV results can feed a QUA query.
- If the referenced query failed or returned no rows, the dependent query is **skipped**, with a message saying why. No broken SQL is sent.
- More than 200 values are split into several statements automatically, and the rows are merged into one result.
- The saved result shows the SQL that was actually sent, with the values filled in.
- Query names match regardless of upper/lower case. The referenced query must come earlier in the batch.

Use chaining only when a subquery can't do the job: values from another system, or a subquery the console rejects. Within one system, `IN ( SELECT … )` is simpler.

### Source code in a batch

A batch can also ask for the source code of repository objects, next to its queries or on its own:

```
#qv batch PO confirmation review  systems=DEV/100

#qv query Task classes
SELECT DISTINCT obj_name FROM e071
 WHERE trkorr = 'DEVK901548' AND pgmid = 'R3TR' AND object = 'CLAS'

#qv code Nexus sources
CLAS ZCL_US_PO_CONFIRM_API, ZCL_US_NEX_PO_CONF_IN
FUGR ZUS_G_NEX_PO_CONF  tests=yes
DDLS ZI_NEX*

#qv code Classes from the query  max=100
CLAS {{@Task classes.OBJ_NAME}}
```

Every line below `#qv code` is one of these:

| Line | Reads |
|---|---|
| `CLAS ZCL_A, ZCL_B` | One or more objects of a type |
| `CLAS ZCL_US_NEX*` | Everything that matches; `*` stands for any characters |
| `CLAS {{@Query name.COLUMN}}` | The names returned by a query of the same batch |
| `TRANSPORT DEVK901548` | Everything with source code in a request (including its tasks) or in a task |
| `PACKAGE ZSET_US_5838` | Everything with source code in a package (not its subpackages) |

| Option | Where | Meaning |
|---|---|---|
| `systems=` | `#qv code` line | As for queries. Source code is the same in every client, so each system is read only once |
| `max=` | `#qv code` line | Largest number of objects per system; the default is 50. The index names the ones left out |
| `tests=yes` | `#qv code` line or a single line | Also read local test classes; they are left out by default. The index says *no test classes* if a class has none |
| `version=inactive` | `#qv code` line or a single line | Read your changes that aren't activated yet |

**Types:** `CLAS` classes, `INTF` interfaces, `PROG` programs, `INCL` includes, `FUGR` function groups (with all includes and function modules), `FUNC` single function modules, `DDLS` CDS views, `DCLS` access controls, `DDLX` metadata extensions, `BDEF` behavior definitions, `SRVD` service definitions, `TABL` tables and structures, `ENHO` enhancement implementations (implicit and explicit enhancements; the code of a BAdI is in its implementing class). Data elements, domains, message classes and customizing have no source code; read them with queries.

**What you get** in the run folder:

```
results\20261223_143000 - PO confirmation review\
    ALL_RESULTS.xml            the query results
    ALL_CODE.txt               all the code, to upload
    code\DEV_100\
        ZCL_US_PO_CONFIRM_API.clas.abap
        ZUS_G_NEX_PO_CONF.fugr.abap
```

- **Upload both files:** in the upload dialog, hold Ctrl and click `ALL_CODE.txt` and `ALL_RESULTS.xml`. If a batch has only code, there is only `ALL_CODE.txt`.
- `ALL_CODE.txt` starts with an index of every object and its status, so nothing can go missing unnoticed. The line numbers are the ones you see in Eclipse; the part header names the editor tab, e.g. *Local Types*.
- A very large extraction is split into `ALL_CODE_1.txt`, `ALL_CODE_2.txt` and so on, never in the middle of an object.
- The files under `code\` contain the plain source. A `/` in a namespace becomes `#`.
- Each code block has its own tab per system. **Double-click** an object to open its saved source.
- Code is read in separate background jobs. If something goes wrong there, the queries are not affected, and `ALL_RESULTS.xml` is saved as soon as the queries are done.

**Before uploading:** `ALL_CODE.txt` contains your company's or client's source code. It is only written to your PC; make sure you are allowed to share it.

To have Claude always answer in this format, add the instruction in [CLAUDE_INSTRUCTIONS.md](CLAUDE_INSTRUCTIONS.md) to your Claude settings.

---

## 3. Daily use

| You want to… | Do this |
|---|---|
| Find a query | Type in the search box. Every word must match the name, tags, description or SQL. |
| Choose systems | Tick them under **Run on**. Every open ABAP project appears there, and your ticks are remembered. |
| Run | Press Enter in the search box or the list, or double-click. |
| Run several queries in one go | Ctrl/Shift-click several rows, then Run. A parameter shared by several queries (for example `tr`) is asked only once. |
| Run on several systems | Tick several systems. Each system runs in parallel in the background. |
| Save a new query | Click **New…**, or Ctrl+N in the list. Use **Duplicate** to start from an existing one. |
| Edit / delete | F2 / Del in the list. |

Each run produces one tab per *system × query*. Ctrl+C on selected rows copies them as tab-separated text. The run is saved automatically:

```
%USERPROFILE%\QueryVault\results\20261212_142501\
    ALL_RESULTS.xml                      ← every result of the run in one file
    DEV_100__Transport_ owners ... .xml
    QUA_100__Transport_ owners ... .xml
```

**Getting results to Claude.** The Results view has four buttons:
- **Copy folder path**: in the chat's upload dialog, paste it into the *File name* box and press Enter. The dialog opens the run folder; pick `ALL_RESULTS.xml`, and `ALL_CODE.txt` if there is one.
- **Show in Explorer**: opens the folder with the file to upload selected, so you can drag it into the chat.
- **Copy as XML / Copy as text**: lets you skip the file and paste straight into the chat. *Text* is the most compact format and also contains the source code of the run.

---

### Reading the result tabs

| Tab | Meaning |
|---|---|
| ✅ green check, normal text, `(12)` | Ran fine; 12 rows |
| 🔵 blue dots, **blue** text, `(5 of 950)` | **Cut off by the row limit**: SAP reported 950 matching rows but only 5 were returned. Raise `rows=` (quick mode) or *Max rows* (saved query) and run again |
| 🔵 blue dots, **blue** text, `(300+)` | **Row limit reached**: exactly the limit came back and SAP gave no larger total (typical with `DISTINCT`), so there *may* be more |
| ❌ red cross, **red** text, `(error)` | SAP rejected the query, or the system isn't open. The tab shows the message and the SQL that was sent |
| ⏭ grey skip, grey text, `(skipped)` | Not sent, because the query it chains from failed or returned nothing. The tab says why |
| Green `</>`, normal text, `(6)` | Source code: all 6 objects were read. The tab turns **red** with `(5 of 6)` if an object could not be read, and **blue** with `(50 of 73)` if `max=` was reached |

The status line sums it up, e.g. *Done: 8 result(s), 1 failed, 1 hit the row limit*. In `ALL_RESULTS.xml` every `<result>` has `status="ok|truncated|error|skipped"` and `maxRows`, plus `truncated="true"` and `truncation="certain"` (SAP reported more rows) or `truncation="possible"` (exactly the limit came back) when the limit was reached. Truncated tabs show a ⚠ line saying which.

### Keyboard shortcuts

Every shortcut is **Ctrl+Alt+Q, then a letter**. Press Ctrl+Alt+Q, let go, and press the letter. You can also keep Ctrl+Alt held while pressing the letter. After Ctrl+Alt+Q, Eclipse shows a small popup listing the letters.

| Keys | Does |
|---|---|
| Ctrl+Alt+Q, **V** | **Quick run** the batch on the clipboard (V as in paste) |
| Ctrl+Alt+Q, **Q** | Open the vault with the cursor in the search box |
| Ctrl+Alt+Q, **R** | Show the **R**esults view |
| Ctrl+Alt+Q, **L** | Run the **L**ast run again (history or quick): same queries, systems and values, without asking |
| Ctrl+Alt+Q, **N** | **N**ew query |
| Ctrl+Alt+Q, **C** | **C**opy the path of the last run's folder, to paste into an upload dialog |
| Ctrl+Alt+Q, **T** | Copy the last run's results as **T**ext |
| Ctrl+Alt+Q, **F** | Open the last run's **F**older in Explorer |

C, T and F also work after an Eclipse restart: they fall back to the newest run saved on disk.
To change any of these keys, go to **Window > Preferences > General > Keys** and type `Query Vault` in the filter.

Inside the vault list: **Enter** runs, **F2** edits, **Del** deletes, **Ctrl+N** creates a new query, and **↓** from the search box moves into the list.

---

## 4. Writing parameterized queries

Use the same ABAP SQL as in the ADT SQL console, with placeholders:

| Placeholder | Becomes |
|---|---|
| `'{{tr}}'` | the value you type, with single quotes escaped |
| `'{{tr:upper}}'` | the value upper-cased (`devk900123` → `DEVK900123`) |
| `'{{user\|DEVELOPER}}'` | the value, or `DEVELOPER` if left empty |
| `IN ( {{objs:list,upper}} )` | `ZPROG, zcl_x` → `'ZPROG', 'ZCL_X'` |
| `{{n:raw}}` | inserted exactly as typed |
| `'%{{name:upper}}%'` | a LIKE search |

Lines starting with `*` or `"` are treated as comments and stripped before sending.
The last value used for each parameter name is pre-filled the next time.

### Starter queries (already in your vault)
- **Transport: owners and objects (request or task)**: give a request *or* a task. Lists the request and all its tasks with owner, status, date, text and every object (E070 / E07T / E071).
- Transports containing an object (LIKE search on the object name)
- Open transports of a user
- Table / structure fields (DD03L + texts)
- Transaction code to program (takes a list)
- Objects in a package (TADIR)

---

## 5. Files and sharing

- `%USERPROFILE%\QueryVault\queries.xml` is your library, in plain XML. You can back it up, put it in git, or share it with colleagues. Edits made outside Eclipse are picked up automatically.
- `state.properties` holds remembered parameter values and ticked systems.
- To keep the vault elsewhere (for example OneDrive), add a line below `-vmargs` in `eclipse.ini`:
  `-Dqueryvault.home=C:\Users\you\OneDrive\QueryVault`

---

## 6. If something doesn't work

Everything that talks to ADT is in two classes in `com.queryvault.adt/src/com/queryvault/adt/adt/`: `AdtBridge.java` (systems, logon, queries) and `AdtSource.java` (source code). They call ADT's API by name at runtime, so the build doesn't need SAP's jars.

- **"Run on" lists no systems:** open (expand) an ABAP project and click *Refresh systems*.
- **A result tab shows `NoSuchMethodException … Available: …`** or another API error: the text names the exact method and argument types, so you can adjust the class.
- **An object of a code tab is red:** the *Remark* column says why, e.g. *Not found* or *No authorization*. The same text is in the index of `ALL_CODE.txt`.
- **A tab shows an SAP SQL error:** it's the same message the SQL console would give. The SQL that was sent is shown below it, with parameters filled in.
