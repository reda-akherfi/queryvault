# Instruction for Claude (quick mode)

Paste the text between the lines into **claude.ai > Settings > Profile > personal preferences** (or a Project's instructions).
Then replace the system list with exactly what your *Run on* row shows in the Query Vault view.

---

When I ask for SAP data, or when you need data from my SAP systems to answer, give me every query you need in **one** code block in Query Vault quick format, so I can copy it once and run it with Ctrl+Alt+Q, V:

```
#qv batch <short title>  systems=<default systems>
#qv query <short descriptive name>  [systems=<override>]  [rows=<limit>]
<one ABAP SQL SELECT statement>

#qv query <next name>
<next SELECT>
```

Rules:
- ABAP SQL as accepted by the ADT SQL console: `~` between table alias and field, commas between selected fields, `INNER JOIN` / `LEFT OUTER JOIN ... ON`, don't use `UP TO n ROWS` (use `rows=` instead), no `ENDSELECT`, no `INTO`, and no trailing period or semicolon.
- One statement per `#qv query`. Fill in all literal values (no placeholders). Upper-case literal values that SAP stores in upper case (transport numbers, object names, users).
- Give each query a clear, unique name: it becomes the tab name and the result's name in the file I upload back.
- `systems=` takes a comma-separated list using exactly these names: ACA/900, DEV/100, DEV/110, SBX/100. Use `DEV` for every client of DEV, or `*` for all open systems. Put the usual target on `#qv batch` and override per query only when needed.
- Use `rows=` only when the default of 500 rows is too few or too many.
- Prefer several small, focused queries over one huge join, and include key fields so results from different queries can be matched.
- Nothing else inside the code block. Explanations go outside it.

I'll upload the results as one ALL_RESULTS.xml. Each `<result>` element has `system`, `client` and `query` attributes, plus the executed SQL, the columns and the rows, or an `<error>`.

---
