package com.ll;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class Sql {
    private final Connection connection;
    private final StringBuilder sqlBuilder;
    private final List<Object> params;
    private final boolean devMode;

    public Sql(Connection connection, boolean devMode) {
        this.connection = connection;
        this.sqlBuilder = new StringBuilder();
        this.params = new ArrayList<>();
        this.devMode = devMode;
    }

    public Sql append(String sql) {
        if (sqlBuilder.length() > 0) {
            sqlBuilder.append(" ");
        }
        sqlBuilder.append(sql);
        return this;
    }

    public Sql append(String sql, Object... parameters) {
        append(sql);
        for (Object param : parameters) {
            params.add(param);
        }
        return this;
    }

    public long insert() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            setParameters(pstmt);
            pstmt.executeUpdate();

            try (ResultSet rs = pstmt.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return 0;
    }

    private void setParameters(PreparedStatement pstmt) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object param = params.get(i);
            pstmt.setObject(i + 1, param);
        }
    }

    private String buildRawSql() {
        String sql = sqlBuilder.toString();
        for (Object param : params) {
            String value;
            if (param instanceof String) {
                value = "'" + param + "'";
            } else if (param instanceof Boolean) {
                value = (Boolean) param ? "1" : "0";
            } else {
                value = String.valueOf(param);
            }
            sql = sql.replaceFirst("\\?", value);
        }
        return sql;
    }
}