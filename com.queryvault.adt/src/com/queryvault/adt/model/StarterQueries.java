package com.queryvault.adt.model;

import java.util.ArrayList;
import java.util.List;

/** Seed content written to queries.xml the first time the vault opens. */
final class StarterQueries {
    private StarterQueries() {}

    static List<SavedQuery> create() {
        List<SavedQuery> l = new ArrayList<>();

        l.add(q("Transport: owners and objects (request or task)",
                "transport tr request task e070 e071 owner objects",
                "Give a request or a task number. Lists the request, all its tasks, who owns each one, and every object they contain. "
                        + "If you give a task, the parent request row is included too.",
                "SELECT h~trkorr, h~strkorr, h~trfunction, h~trstatus, h~as4user, h~as4date, t~as4text,\n"
                        + "       o~pgmid, o~object, o~obj_name, o~objfunc\n"
                        + "  FROM e070 AS h\n"
                        + "  LEFT OUTER JOIN e07t AS t ON t~trkorr = h~trkorr AND t~langu = 'E'\n"
                        + "  LEFT OUTER JOIN e071 AS o ON o~trkorr = h~trkorr\n"
                        + " WHERE h~trkorr = '{{tr:upper}}'\n"
                        + "    OR h~strkorr = '{{tr:upper}}'\n"
                        + "    OR h~trkorr IN ( SELECT strkorr FROM e070 WHERE trkorr = '{{tr:upper}}' )\n"
                        + " ORDER BY h~strkorr, h~trkorr, o~pgmid, o~object, o~obj_name",
                2000));

        l.add(q("Transports containing an object",
                "transport tr e071 object history where used",
                "Every request/task that contains objects matching a name. Use % as a wildcard, e.g. ZCL_LACOSTE%.",
                "SELECT o~trkorr, h~strkorr, h~as4user, h~trstatus, h~as4date, o~pgmid, o~object, o~obj_name\n"
                        + "  FROM e071 AS o\n"
                        + " INNER JOIN e070 AS h ON h~trkorr = o~trkorr\n"
                        + " WHERE o~obj_name LIKE '{{obj_name:upper}}'\n"
                        + " ORDER BY h~as4date DESCENDING, o~trkorr",
                1000));

        l.add(q("Open transports of a user",
                "transport tr user modifiable open e070",
                "Requests and tasks still modifiable (status D or L) for one user.",
                "SELECT h~trkorr, h~strkorr, h~trfunction, h~trstatus, h~as4date, t~as4text\n"
                        + "  FROM e070 AS h\n"
                        + "  LEFT OUTER JOIN e07t AS t ON t~trkorr = h~trkorr AND t~langu = 'E'\n"
                        + " WHERE h~as4user = '{{user:upper}}'\n"
                        + "   AND h~trstatus IN ( 'D', 'L' )\n"
                        + " ORDER BY h~as4date DESCENDING",
                500));

        l.add(q("Table / structure fields",
                "ddic table fields dd03l columns structure",
                "Field list of a table or structure with key flag, data element, type and English short text.",
                "SELECT f~position, f~fieldname, f~keyflag, f~rollname, f~datatype, f~leng, f~decimals, t~ddtext\n"
                        + "  FROM dd03l AS f\n"
                        + "  LEFT OUTER JOIN dd04t AS t ON t~rollname = f~rollname AND t~ddlanguage = 'E' AND t~as4local = 'A'\n"
                        + " WHERE f~tabname = '{{table:upper}}'\n"
                        + "   AND f~as4local = 'A'\n"
                        + " ORDER BY f~position",
                1000));

        l.add(q("Transaction code to program",
                "tcode transaction program tstc",
                "Program and screen behind one or more transaction codes, e.g.  VA01 ME21N  (list).",
                "SELECT c~tcode, c~pgmna, c~dypno, t~ttext\n"
                        + "  FROM tstc AS c\n"
                        + "  LEFT OUTER JOIN tstct AS t ON t~tcode = c~tcode AND t~sprsl = 'E'\n"
                        + " WHERE c~tcode IN ( {{tcodes:list,upper}} )",
                500));

        l.add(q("Objects in a package",
                "package devclass tadir objects",
                "Repository objects assigned to a package.",
                "SELECT pgmid, object, obj_name, author, created_on\n"
                        + "  FROM tadir\n"
                        + " WHERE devclass = '{{package:upper}}'\n"
                        + " ORDER BY object, obj_name",
                2000));
        return l;
    }

    private static SavedQuery q(String name, String tags, String desc, String sql, int rows) {
        SavedQuery q = new SavedQuery();
        q.name = name;
        q.tags = tags;
        q.description = desc;
        q.sql = sql;
        q.maxRows = rows;
        return q;
    }
}
