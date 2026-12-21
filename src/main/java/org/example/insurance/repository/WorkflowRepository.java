package org.example.insurance.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;

@ApplicationScoped
public class WorkflowRepository {

    @Inject
    DataSource source;

    @Inject
    com.fasterxml.jackson.databind.ObjectMapper json;

    /** Borrow a JDBC connection; the caller owns closing it and any explicit transaction. */
    public Connection connection() throws SQLException {
        return source.getConnection();
    }

    /**
     * Bind positional SQL parameters and return rows keyed by column labels. Decode JSON/JSONB
     * and normalize UUID/date values for API use. The connection overload participates in the
     * caller transaction; the convenience overload opens and closes its own connection.
     */
    public List<Map<String, Object>> query(String sql, Object... args) {
        try (Connection c = connection()) {
            return query(c, sql, args);
        } catch (SQLException e) {
            throw new IllegalStateException("Database operation failed", e);
        }
    }

    /**
     * Bind positional SQL parameters and return rows keyed by column labels. Decode JSON/JSONB
     * and normalize UUID/date values for API use. The connection overload participates in the
     * caller transaction; the convenience overload opens and closes its own connection.
     */
    public List<Map<String, Object>> query(
        Connection c,
        String sql,
        Object... args
    ) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            try (ResultSet r = p.executeQuery()) {
                List<Map<String, Object>> rows = new ArrayList<>();
                while (r.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                        Object v = r.getObject(i);
                        if (
                            v instanceof org.postgresql.util.PGobject pg &&
                            Set.of("json", "jsonb").contains(pg.getType())
                        ) {
                            try {
                                v = json.readValue(pg.getValue(), Object.class);
                            } catch (java.io.IOException e) {
                                throw new SQLException("Invalid JSON", e);
                            }
                        }
                        row.put(
                            r.getMetaData().getColumnLabel(i),
                            v instanceof UUID ||
                                v instanceof Timestamp ||
                                v instanceof java.sql.Date
                                ? v.toString()
                                : v
                        );
                    }
                    rows.add(row);
                }
                return rows;
            }
        }
    }

    /**
     * Execute a parameterized write on the caller connection without committing its transaction.
     */
    public void execute(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            p.executeUpdate();
        }
    }
}
