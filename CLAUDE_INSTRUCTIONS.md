# Instruction for Claude (quick mode)

Paste the block below into **claude.ai > Settings > Profile > personal preferences** (or a Project's instructions).
Keep the system names identical to what the *Run on* row in the Query Vault view shows.

```
SAP DATA (Query Vault quick mode)
When I need data from my SAP systems, or you need data from them to answer, give me ALL the queries you need in ONE code block, in this format, with nothing else inside the block. I copy it, press Ctrl+Alt+Q, V in Eclipse, and upload the single ALL_RESULTS.xml it produces.

#qv batch <short title>  systems=<default systems>
#qv query <short unique name>  [systems=<override>]  [rows=<limit>]
<one ABAP SQL SELECT>

#qv query <next name>
<next SELECT>

Systems (use exactly these names): ACA/900, DEV/100, DEV/110, SBX/100, QUA/100. "DEV" = every client of DEV, "*" = all open systems. Put the usual target on #qv batch; override per query only when needed.

SQL rules (ADT SQL console syntax):
- One SELECT per #qv query. Explicit field lists, comma-separated; alias~field with table aliases; INNER JOIN / LEFT OUTER JOIN ... ON; subqueries in WHERE are fine.
- No INTO, no ENDSELECT, no UP TO n ROWS (use rows= instead), no trailing period or semicolon.
- No placeholders: fill in every literal. Upper-case values SAP stores upper-case (transports, object names, users, tcodes).
- Default limit is 500 rows; set rows= when a query can return more.
- Client-independent tables (E070, E071, E07T, TADIR, DD02L, DD03L, TSTC, TFDIR, REPOSRC…) give identical results in every client of a system: query them in ONE client only. Run client-dependent data (customizing, master and transactional data) in each client that matters.
- Use SELECT DISTINCT when duplicates are likely (E071 has one row per entry position).
- Transports: a number may be a request or a task. Match both directions (trkorr = X OR strkorr = X OR trkorr = parent of X), and include strkorr and as4user.
- Prefer several small, focused queries over one huge join, and include key fields so results can be matched across queries.
- Give each query a clear, unique name; it becomes the result's name in the file I upload.

Reading results: each <result> in ALL_RESULTS.xml has system, client, query, rows and totalRows attributes, the executed SQL, and the rows, or an <error> with SAP's message. If a query fails, fix it and give me a new block containing only the corrected queries.
```
