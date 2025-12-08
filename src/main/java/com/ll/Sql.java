package com.ll;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Sql {
    private final Connection connection;
    private final StringBuilder sqlBuilder;
    private final List<Object> params;
    private final boolean devMode;
    private static final ObjectMapper objectMapper;

    static {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.setPropertyNamingStrategy(PropertyNamingStrategies.LOWER_CAMEL_CASE);
    }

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

    public Sql appendIn(String sql, Object... parameters) {
        Object[] actualParams = parameters;

        if (parameters.length == 1 && parameters[0] != null && parameters[0].getClass().isArray()) {
            if (parameters[0] instanceof Object[]) {
                actualParams = (Object[]) parameters[0];
            } else if (parameters[0] instanceof long[]) {
                long[] arr = (long[]) parameters[0];
                actualParams = new Object[arr.length];
                for (int i = 0; i < arr.length; i++) {
                    actualParams[i] = arr[i];
                }
            } else if (parameters[0] instanceof int[]) {
                int[] arr = (int[]) parameters[0];
                actualParams = new Object[arr.length];
                for (int i = 0; i < arr.length; i++) {
                    actualParams[i] = arr[i];
                }
            }
        }

        StringBuilder placeholders = new StringBuilder();
        for (int i = 0; i < actualParams.length; i++) {
            if (i > 0) {
                placeholders.append(", ");
            }
            placeholders.append("?");
            params.add(actualParams[i]);
        }

        String modifiedSql = sql.replaceFirst("\\?", placeholders.toString());

        if (sqlBuilder.length() > 0) {
            sqlBuilder.append(" ");
        }
        sqlBuilder.append(modifiedSql);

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

    public int update() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            return pstmt.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public int delete() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            return pstmt.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public List<Map<String, Object>> selectRows() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        List<Map<String, Object>> rows = new ArrayList<>();

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                ResultSetMetaData metaData = rs.getMetaData();
                int columnCount = metaData.getColumnCount();

                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= columnCount; i++) {
                        String columnName = metaData.getColumnName(i);
                        Object value = rs.getObject(i);

                        if (value instanceof byte[] && metaData.getColumnType(i) == Types.BIT) {
                            byte[] bytes = (byte[]) value;
                            value = bytes.length > 0 && bytes[0] != 0;
                        }

                        row.put(columnName, value);
                    }
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return rows;
    }

    public Map<String, Object> selectRow() {
        List<Map<String, Object>> rows = selectRows();
        return rows.isEmpty() ? null : rows.get(0);
    }

    public <T> List<T> selectRows(Class<T> clazz) {
        List<Map<String, Object>> rows = selectRows();
        List<T> result = new ArrayList<>();

        for (Map<String, Object> row : rows) {
            result.add(objectMapper.convertValue(row, clazz));
        }

        return result;
    }

    public <T> T selectRow(Class<T> clazz) {
        Map<String, Object> row = selectRow();
        return row == null ? null : objectMapper.convertValue(row, clazz);
    }

    public LocalDateTime selectDatetime() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getObject(1, LocalDateTime.class);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return null;
    }

    public Long selectLong() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return null;
    }

    public List<Long> selectLongs() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        List<Long> result = new ArrayList<>();

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getLong(1));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return result;
    }

    public String selectString() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString(1);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return null;
    }

    public Boolean selectBoolean() {
        String sql = sqlBuilder.toString();

        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    Object value = rs.getObject(1);

                    if (value instanceof Boolean) {
                        return (Boolean) value;
                    } else if (value instanceof Number) {
                        return ((Number) value).intValue() != 0;
                    } else if (value instanceof byte[]) {
                        byte[] bytes = (byte[]) value;
                        return bytes.length > 0 && bytes[0] != 0;
                    } else if (value instanceof String) {
                        return Boolean.parseBoolean((String) value);
                    }
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return null;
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