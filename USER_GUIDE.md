# Query Vault for Eclipse ADT

A searchable library of parameterized ABAP SQL queries inside Eclipse. You can run one query or several at once on any of your ABAP projects (ACA/900, DEV/100, DEV/110, SBX/100, QUAL/100 …), see every result in tabs, and get a single XML file per run that's ready to upload.

Nothing is installed or configured in SAP. The plug-in reuses each ADT project's existing connection and logon, and sends your SQL to the same backend service the ADT SQL console uses. It has the same read-only behaviour and the same authorizations. All files stay in `%USERPROFILE%\QueryVault`.

---

## 1. Install

1. In Eclipse (with ADT), go to **Help > Install New Software… > Add…**. Use Name `Query Vault` and Location `https://reda-akherfi.github.io/queryvault/`.
2. Untick **Contact all update sites during install to find required software**.
3. Tick **Query Vault for ADT**, then click Next and Finish. If it warns about unsigned content, choose **Install anyway**. Restart when asked.
4. Go to **Window > Show View > Other… > Query Vault** and open both *Query Vault* and *Query Vault Results*.
   Keyboard: **Ctrl+Alt+Q, Q** jumps to the search box (see *Keyboard shortcuts* below).

**To update:** do the same steps with the `Query Vault` site selected; the new version shows up as an update. Don't use *Help > Check for Updates*: it checks every site, not just this one.
**To remove:** go to **Help > About > Installation Details**, select *Query Vault for ADT* and click **Uninstall**.

---

## 2. Daily use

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
- **Copy file path**: in the chat's upload dialog, paste it into the *File name* box and press Enter. That's one upload for the whole run.
- **Show in Explorer**: opens the folder with `ALL_RESULTS.xml` selected, so you can drag it into the chat.
- **Copy as XML / Copy as text**: lets you skip the file and paste straight into the chat. *Text* is the most compact format.

---

### Keyboard shortcuts

Every shortcut is **Ctrl+Alt+Q, then a letter**. Press Ctrl+Alt+Q, let go, and press the letter. You can also keep Ctrl+Alt held while pressing the letter. After Ctrl+Alt+Q, Eclipse shows a small popup listing the letters.

| Keys | Does |
|---|---|
| Ctrl+Alt+Q, **Q** | Open the vault with the cursor in the search box |
| Ctrl+Alt+Q, **R** | Show the **R**esults view |
| Ctrl+Alt+Q, **L** | Run the **L**ast run again: same queries, systems and parameter values, without asking |
| Ctrl+Alt+Q, **N** | **N**ew query |
| Ctrl+Alt+Q, **C** | **C**opy the path of the last run's `ALL_RESULTS.xml`, to paste into an upload dialog |
| Ctrl+Alt+Q, **T** | Copy the last run's results as **T**ext |
| Ctrl+Alt+Q, **F** | Open the last run's **F**older in Explorer |

C, T and F also work after an Eclipse restart: they fall back to the newest run saved on disk.
To change any of these keys, go to **Window > Preferences > General > Keys** and type `Query Vault` in the filter.

Inside the vault list: **Enter** runs, **F2** edits, **Del** deletes, **Ctrl+N** creates a new query, and **↓** from the search box moves into the list.

---

## 3. Writing parameterized queries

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

## 4. Files and sharing

- `%USERPROFILE%\QueryVault\queries.xml` is your library, in plain XML. You can back it up, put it in git, or share it with colleagues. Edits made outside Eclipse are picked up automatically.
- `state.properties` holds remembered parameter values and ticked systems.
- To keep the vault elsewhere (for example OneDrive), add a line below `-vmargs` in `eclipse.ini`:
  `-Dqueryvault.home=C:\Users\you\OneDrive\QueryVault`

---

## 5. If something doesn't work

Everything that talks to ADT is in one class: `com.queryvault.adt/src/com/queryvault/adt/adt/AdtBridge.java`. It calls ADT's API by name at runtime, so the build doesn't need SAP's jars.

- **"Run on" lists no systems:** open (expand) an ABAP project and click *Refresh systems*.
- **A result tab shows `NoSuchMethodException … Available: …`** or another API error: the text names the exact method and argument types, so you can adjust `AdtBridge.java`.
- **A tab shows an SAP SQL error:** it's the same message the SQL console would give. The SQL that was sent is shown below it, with parameters filled in.
