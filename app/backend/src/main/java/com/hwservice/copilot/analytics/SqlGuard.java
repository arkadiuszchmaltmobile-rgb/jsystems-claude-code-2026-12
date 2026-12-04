package com.hwservice.copilot.analytics;

import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.statement.select.WithItem;
import net.sf.jsqlparser.util.TablesNamesFinder;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Code-side analytics guard (ADR-004 §3.4 step 2, D-DB-02, AC-58): exactly one SELECT on allow-listed tables, no
 * semicolon, no INTO / FOR UPDATE, no file or system functions. Independent of the read-only database user.
 */
public class SqlGuard {

    public sealed interface Result permits Accepted, Rejected {
    }

    public record Accepted(Set<String> tables) implements Result {
    }

    public record Rejected(String reasonPl) implements Result {
    }

    public static final Set<String> ALLOWED_TABLES =
            Set.of("products", "customers", "orders", "order_items", "complaints", "v_cases");

    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(CSVREAD|CSVWRITE|FILE_READ|FILE_WRITE|LINK_SCHEMA|RUNSCRIPT|SCRIPT|CALL|INFORMATION_SCHEMA)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INTO_OR_LOCK = Pattern.compile("\\bINTO\\b|\\bFOR\\s+UPDATE\\b",
            Pattern.CASE_INSENSITIVE);

    public Result check(String sql) {
        if (sql == null || sql.isBlank()) {
            return new Rejected("Zapytanie jest puste.");
        }
        String code = codeOnly(sql);
        if (code.indexOf(';') >= 0) {
            return new Rejected("Dozwolone jest tylko jedno zapytanie SELECT, bez średnika.");
        }
        if (FORBIDDEN.matcher(code).find()) {
            return new Rejected("Zapytanie używa niedozwolonej funkcji lub schematu systemowego.");
        }
        if (INTO_OR_LOCK.matcher(code).find()) {
            return new Rejected("SELECT … INTO i FOR UPDATE są niedozwolone.");
        }
        Statements statements;
        try {
            statements = CCJSqlParserUtil.parseStatements(sql);
        } catch (JSQLParserException | RuntimeException e) {
            return new Rejected("Nie udało się przeanalizować zapytania. Użyj jednego zapytania SELECT w dialekcie H2.");
        }
        if (statements == null || statements.size() != 1) {
            return new Rejected("Dozwolone jest tylko jedno zapytanie SELECT.");
        }
        Statement statement = statements.get(0);
        if (!(statement instanceof Select select)) {
            return new Rejected("Dozwolone są tylko zapytania SELECT.");
        }
        var cteNames = new TreeSet<String>();
        if (select.getWithItemsList() != null) {
            for (WithItem<?> item : select.getWithItemsList()) {
                cteNames.add(normalize(item.getUnquotedAliasName()));
            }
        }
        Set<String> found;
        try {
            found = new TablesNamesFinder().getTables(statement);
        } catch (RuntimeException e) {
            return new Rejected("Nie udało się ustalić tabel użytych w zapytaniu.");
        }
        var tables = new TreeSet<String>();
        for (String name : found) {
            String table = normalize(name);
            if (cteNames.contains(table)) {
                continue;
            }
            if (!ALLOWED_TABLES.contains(table)) {
                return new Rejected("Niedozwolona tabela: " + name + ". Dostępne: " + String.join(", ", new TreeSet<>(ALLOWED_TABLES)) + ".");
            }
            tables.add(table);
        }
        if (tables.isEmpty()) {
            return new Rejected("Zapytanie musi odczytywać co najmniej jedną z dostępnych tabel.");
        }
        return new Accepted(Set.copyOf(tables));
    }

    /** Lower-case table name without quotes; the PUBLIC schema prefix is dropped, any other schema is kept. */
    static String normalize(String name) {
        String n = name == null ? "" : name.replace("\"", "").replace("`", "").trim().toLowerCase(Locale.ROOT);
        return n.startsWith("public.") ? n.substring("public.".length()) : n;
    }

    /** SQL text with string literals, quoted identifiers and comments blanked out. */
    static String codeOnly(String sql) {
        var out = new StringBuilder(sql.length());
        int i = 0;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            if (c == '\'' || c == '"') {
                int j = i + 1;
                while (j < sql.length()) {
                    if (sql.charAt(j) == c) {
                        if (j + 1 < sql.length() && sql.charAt(j + 1) == c) {
                            j += 2;
                            continue;
                        }
                        break;
                    }
                    j++;
                }
                out.append(c == '"' ? " x " : " '' ");
                i = j + 1;
            } else if (c == '-' && i + 1 < sql.length() && sql.charAt(i + 1) == '-') {
                int end = sql.indexOf('\n', i);
                i = end < 0 ? sql.length() : end;
                out.append(' ');
            } else if (c == '/' && i + 1 < sql.length() && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                i = end < 0 ? sql.length() : end + 2;
                out.append(' ');
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
