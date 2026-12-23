# Changelog

## 2.1.1

- Enhancements: the index says which class and method (or program) a source code plug-in enhances, and which class implements a BAdI

## 2.1.0

- New type `ENHO`: reads the code of enhancement implementations (implicit and explicit source code plug-ins). For a BAdI implementation, the index says that the code is in its implementing class
- Transports and packages include `ENHO` objects; before, they were listed as having no source code
- `ALL_CODE.txt` is split at 200,000 instead of 300,000 characters, so that Claude can open every file in full

## 2.0.1

Corrections after the first run on a real system.

- Local types, macros and test classes of a class: if SAP has them but they could not be read, the object is now marked *partial* with the reason. Before, they were left out without a word
- `tests=yes`: the index says *no test classes* if a class has none
- Function groups: the generated include `…$01` is left out, and `…T00` of maintenance dialogs is no longer mistaken for a test include

## 2.0.0

**New: source code.** A batch can now ask for the source code of repository objects next to its queries.

- `#qv code` blocks list objects by name, wildcard (`CLAS ZCL_US_NEX*`), values of a query (`CLAS {{@Task classes.OBJ_NAME}}`), `TRANSPORT` or `PACKAGE`
- Classes, interfaces, programs, includes, function groups, function modules, CDS views, access controls, metadata extensions, behavior definitions, service definitions, tables and structures
- One clean file per object under `code\`, plus `ALL_CODE.txt`: an index and all sources with the line numbers of the Eclipse editor
- Options `max=`, `tests=yes` and `version=inactive`
- The same object on two systems: identical copies are written once, different ones are marked
- One tab per code block with the status of every object; a double-click opens the source
- Read-only: the plug-in sends the same requests the ADT editors use to show source code

**Unchanged:** queries, chaining, the saved library and `ALL_RESULTS.xml`. Code is read in separate background jobs, and the query results are saved without waiting for it.

## 1.1.0

The last version with queries only.

- History mode: a searchable library of saved, parameterized queries, run on several systems at once
- Quick mode: run a pasted `#qv` batch on the systems it names (Ctrl+Alt+Q, V)
- Chained queries: `{{@Query name.COLUMN}}`
- Coloured result tabs, and a clear warning when a result is cut off by its row limit
- One `ALL_RESULTS.xml` per run

To install it from the zip file, see *Going back to an older version* in the user guide of 2.0.0.
