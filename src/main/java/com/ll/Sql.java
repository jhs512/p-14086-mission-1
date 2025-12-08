package com.ll;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.SneakyThrows; // 체크 예외를 언체크 예외로 감싸주는 롬복

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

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
        Collections.addAll(params, parameters);
        return this;
    }

    public Sql appendIn(String sql, Object... parameters) {
        Object[] actualParams = normalizeArrayParams(parameters);

        if (actualParams.length == 0) {
            return this;
        }

        String placeholders = String.join(", ", Collections.nCopies(actualParams.length, "?"));
        String modifiedSql = sql.replaceFirst("\\?", placeholders);

        append(modifiedSql);
        Collections.addAll(params, actualParams);

        return this;
    }

    private Object[] normalizeArrayParams(Object[] parameters) {
        if (parameters.length == 1 && parameters[0] != null && parameters[0].getClass().isArray()) {
            Object array = parameters[0];
            if (array instanceof Object[]) {
                return (Object[]) array;
            } else if (array instanceof long[]) {
                return LongStream.of((long[]) array).boxed().toArray();
            } else if (array instanceof int[]) {
                return IntStream.of((int[]) array).boxed().toArray();
            }
        }
        return parameters;
    }

    public long insert() {
        return execute(pstmt -> {
            pstmt.executeUpdate();
            try (ResultSet rs = pstmt.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }, true);
    }

    public int update() {
        return execute(PreparedStatement::executeUpdate, false);
    }

    public int delete() {
        return update();
    }

    public List<Map<String, Object>> selectRows() {
        return executeQuery(rs -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            ResultSetMetaData metaData = rs.getMetaData();
            int columnCount = metaData.getColumnCount();

            // 성능 최적화: 컬럼 이름을 반복문 밖에서 미리 추출 (캐싱)
            String[] columnNames = new String[columnCount];
            for (int i = 0; i < columnCount; i++) {
                columnNames[i] = metaData.getColumnName(i + 1);
            }

            while (rs.next()) {
                rows.add(mapRow(rs, metaData, columnNames));
            }
            return rows;
        });
    }

    public Map<String, Object> selectRow() {
        List<Map<String, Object>> rows = selectRows();
        return rows.isEmpty() ? null : rows.get(0);
    }

    public <T> List<T> selectRows(Class<T> clazz) {
        return selectRows().stream()
                .map(row -> objectMapper.convertValue(row, clazz))
                .collect(Collectors.toList());
    }

    public <T> T selectRow(Class<T> clazz) {
        Map<String, Object> row = selectRow();
        return row == null ? null : objectMapper.convertValue(row, clazz);
    }

    public LocalDateTime selectDatetime() {
        return selectScalar(rs -> rs.getObject(1, LocalDateTime.class));
    }

    public Long selectLong() {
        return selectScalar(rs -> rs.getLong(1));
    }

    public List<Long> selectLongs() {
        return executeQuery(rs -> {
            List<Long> result = new ArrayList<>();
            while (rs.next()) {
                result.add(rs.getLong(1));
            }
            return result;
        });
    }

    public String selectString() {
        return selectScalar(rs -> rs.getString(1));
    }

    public Boolean selectBoolean() {
        return selectScalar(this::parseBooleanFromResultSet);
    }

    // --- Helper Methods ---

    private <T> T execute(StatementExecutor<T> executor, boolean returnGeneratedKeys) {
        logDebug();
        String sql = sqlBuilder.toString();
        int autoGeneratedKeys = returnGeneratedKeys ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS;

        try (PreparedStatement pstmt = connection.prepareStatement(sql, autoGeneratedKeys)) {
            setParameters(pstmt);
            return executor.execute(pstmt);
        } catch (SQLException e) {
            throw new RuntimeException(e); // 혹은 커스텀 예외(SqlException) 사용 권장
        }
    }

    private <T> T executeQuery(ResultSetExtractor<T> extractor) {
        logDebug();
        String sql = sqlBuilder.toString();

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                return extractor.extract(rs);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private <T> T selectScalar(ScalarExtractor<T> extractor) {
        return executeQuery(rs -> rs.next() ? extractor.extract(rs) : null);
    }

    // 성능 최적화: 미리 추출한 columnNames 배열을 사용
    private Map<String, Object> mapRow(ResultSet rs, ResultSetMetaData metaData, String[] columnNames) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        int columnCount = columnNames.length;

        for (int i = 0; i < columnCount; i++) {
            String columnName = columnNames[i];
            int columnIndex = i + 1;
            Object value = rs.getObject(columnIndex);

            if (value instanceof byte[] && metaData.getColumnType(columnIndex) == Types.BIT) {
                byte[] bytes = (byte[]) value;
                value = bytes.length > 0 && bytes[0] != 0;
            }

            row.put(columnName, value);
        }
        return row;
    }

    private Boolean parseBooleanFromResultSet(ResultSet rs) throws SQLException {
        Object value = rs.getObject(1);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof byte[]) {
            byte[] bytes = (byte[]) value;
            return bytes.length > 0 && bytes[0] != 0;
        }
        if (value instanceof String) return Boolean.parseBoolean((String) value);
        return false;
    }

    private void setParameters(PreparedStatement pstmt) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            pstmt.setObject(i + 1, params.get(i));
        }
    }

    private void logDebug() {
        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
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

            // 안전성 강화: 파라미터 값에 $, \ 등의 정규식 특수문자가 포함되어 있을 경우 에러 방지
            // Matcher.quoteReplacement 사용
            sql = sql.replaceFirst("\\?", Matcher.quoteReplacement(value));
        }
        return sql;
    }

    @FunctionalInterface
    interface StatementExecutor<T> {
        T execute(PreparedStatement pstmt) throws SQLException;
    }

    @FunctionalInterface
    interface ResultSetExtractor<T> {
        T extract(ResultSet rs) throws SQLException;
    }

    @FunctionalInterface
    interface ScalarExtractor<T> {
        T extract(ResultSet rs) throws SQLException;
    }
}