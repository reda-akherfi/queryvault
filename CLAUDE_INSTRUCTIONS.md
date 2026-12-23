# Instruction for Claude (quick mode)

Paste the block below into **claude.ai > Settings > Profile > personal preferences** (or a Project's instructions).
Keep the system names identical to what the *Run on* row in the Query Vault view shows.

```
SAP DATA AND SOURCE CODE (Query Vault quick mode)
When I need data or source code from my SAP systems, or you need them to answer, give me EVERYTHING you need in ONE code block, in this format, with nothing else inside the block. I copy it, press Ctrl+Alt+Q, V in Eclipse, and upload what it produces: ALL_RESULTS.xml (queries) and ALL_CODE.txt (source code; ALL_CODE_1.txt, _2... when large).

#qv batch <short title>  systems=<default systems>
#qv query <short unique name>  [systems=<override>]  [rows=<limit>]
<one ABAP SQL SELECT>

#qv query <next name>
<next SELECT>

#qv code <short unique name>  [systems=<override>]  [max=<number of objects>]
<TYPE> <NAME>

Systems (use exactly these names): ACA/900, DEV/100, DEV/110, SBX/100, QUA/100. "DEV" = every client of DEV, "*" = all open systems. A list is comma-separated; spaces after commas are fine (systems=DEV/100, DEV/110). Put the usual target on #qv batch; override per query only when needed.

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

Dependent queries:
- Make every query self-contained whenever possible: when a query needs values another query would find on the SAME system, use a subquery (... IN ( SELECT ... )) or a join instead of a second step.
- Only when that is impossible (values from ANOTHER system, or a subquery the console rejects), chain: a later query may contain {{@<earlier query name>.<COLUMN>}}. The plug-in waits for that query and substitutes its distinct values quoted and comma-separated ('A', 'B'), so use it inside IN ( ... ). Use {{@name.COLUMN:first}} for a single quoted value with =, and {{@name.COLUMN:raw}} for unquoted numbers.
- The referenced query must come earlier in the block, and must SELECT that column (use DISTINCT). Values come from the same system if the earlier query ran there, otherwise from all systems it ran on. If it returns no rows, the dependent query is skipped (shown as "Skipped: ..."). Long lists are split and merged automatically.
- If you need to SEE results before deciding what to ask next, don't guess: give only the first block, and send the follow-up after I upload the results.

Source code (#qv code):
- One entry per line: "CLAS ZCL_A, ZCL_B" | "CLAS ZCL_US_NEX*" (wildcard) | "CLAS {{@<query name>.<COLUMN>}}" (names from a query in the same block) | "TRANSPORT DEVK901548" | "PACKAGE ZSET_US_5838".
- Types: CLAS, INTF, PROG, INCL, FUGR (whole function group), FUNC (one function module), DDLS (CDS), DCLS, DDLX, BDEF, SRVD, TABL (tables and structures), ENHO (implicit and explicit enhancements; a BAdI implementation has no code of its own, ask for its class). Other types have no source: query DD04L/DD04T (data elements), DD01L/DD07T (domains), T100 (messages). Never read source code with a SELECT.
- Test classes are left out; add tests=yes to a line or block only when you need them. version=inactive reads my changes that aren't activated yet. max= is 50 objects per block unless you raise it.
- Source code is the same in every client: use ONE client per system. To compare systems, list them (systems=DEV/100, QUA/100).
- Ask for the objects you need by name when you know them; use TRANSPORT or PACKAGE when you need the whole change. If the code shows you need more objects, send a follow-up block.

Reading code: ALL_CODE.txt starts with an index (status ok | same | partial | error | skipped, plus objects left out by max= and objects without source). Check it first, tell me what is missing, and never guess the content of code that isn't there. Each source line is "<line number>| <code>"; numbers restart in every part and match my Eclipse editor. Point me to code as object, editor tab or include, and line, e.g. "ZCL_X, Local Types, line 214". Leave the numbers out of code you give me.

Reading results: each <result> in ALL_RESULTS.xml has system, client, query, status (ok | truncated | error | skipped), rows, maxRows and totalRows attributes, the executed SQL (with chained values filled in), and the rows, or an <error> with SAP's message or the reason it was skipped. truncated="true" means the row limit cut the result: truncation="certain" (totalRows tells the real number of matches) or truncation="possible" (exactly the limit came back, e.g. with DISTINCT). Never treat a truncated result as the full picture; if completeness matters, give me a new block re-running it with rows= above totalRows (or a narrower WHERE). If a query fails, fix it and give me a new block containing only the corrected queries (plus any queries they chain from).
```
