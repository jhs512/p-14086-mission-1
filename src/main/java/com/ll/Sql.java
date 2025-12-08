package com.ll;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.SneakyThrows;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/**
 * 타입 안전한 결과 매핑을 제공하는 플루언트(Fluent) SQL 빌더 및 실행기.
 *
 * <p>JDBC PreparedStatement 작업을 캡슐화하고 Jackson을 사용하여 객체 매핑을 수행함.
 * 각 Sql 인스턴스는 특정 연결에 바인딩되며 스레드 안전하지 않음(Not Thread-Safe).
 *
 * <p><strong>중요:</strong> Sql 인스턴스는 일회용임.
 * 최종 연산(insert/update/delete/select*) 호출 후에는 재사용할 수 없음.
 *
 * <p>사용 예시:
 * <pre>{@code
 * Sql sql = db.genSql();
 * List<Article> articles = sql
 * .append("SELECT * FROM article")
 * .append("WHERE created_date > ?", LocalDateTime.now().minusDays(7))
 * .append("ORDER BY id DESC")
 * .selectRows(Article.class);
 * }</pre>
 *
 * @see SimpleDb#genSql()
 */
public class Sql {
    private static final String EMPTY_SQL_ERROR = "SQL query is empty";
    private static final int INITIAL_PARAMS_CAPACITY = 8;

    private final Connection connection;
    private final StringBuilder sqlBuilder;
    private final List<Object> params;
    private final boolean devMode;
    private boolean executed = false; // 재사용 방지 플래그

    private static final ObjectMapper objectMapper;

    static {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.setPropertyNamingStrategy(PropertyNamingStrategies.LOWER_CAMEL_CASE);
    }

    /**
     * 패키지 전용 생성자. 인스턴스 생성 시 {@link SimpleDb#genSql()} 사용.
     */
    Sql(Connection connection, boolean devMode) {
        this.connection = Objects.requireNonNull(connection, "connection cannot be null");
        this.sqlBuilder = new StringBuilder(256);
        this.params = new ArrayList<>(INITIAL_PARAMS_CAPACITY);
        this.devMode = devMode;
    }

    // ==================== Query Building ====================

    /**
     * SQL 구문 조각을 쿼리에 추가함.
     * 조각 사이에 공백을 자동으로 추가함.
     *
     * @param sql SQL 구문 조각 (null 불가)
     * @return 체이닝을 위한 Sql 인스턴스
     * @throws NullPointerException sql이 null인 경우 발생
     */
    public Sql append(String sql) {
        Objects.requireNonNull(sql, "SQL fragment cannot be null");
        ensureNotExecuted();

        if (sqlBuilder.length() > 0) {
            sqlBuilder.append(" ");
        }
        sqlBuilder.append(sql);
        return this;
    }

    /**
     * 바인딩 파라미터가 포함된 SQL 구문 조각을 추가함.
     * 파라미터는 '?' 플레이스홀더 순서대로 바인딩됨.
     *
     * @param sql '?' 플레이스홀더가 포함된 SQL 구문 조각
     * @param parameters 바인딩할 값 목록 (비어있을 수 있음)
     * @return 체이닝을 위한 Sql 인스턴스
     * @throws NullPointerException sql이 null인 경우 발생
     */
    public Sql append(String sql, Object... parameters) {
        append(sql);
        if (parameters != null && parameters.length > 0) {
            Collections.addAll(params, parameters);
        }
        return this;
    }

    /**
     * IN 절 확장이 포함된 SQL 구문 조각을 추가함.
     * 단일 '?' 플레이스홀더를 배열 크기에 맞춰 '(?, ?, ...)' 형태로 확장함.
     *
     * <p>가변 인자(Varargs)와 배열 모두 처리 가능:
     * <ul>
     * <li>{@code appendIn("id IN (?)", 1, 2, 3)} → {@code id IN (?, ?, ?)}</li>
     * <li>{@code appendIn("id IN (?)", new Long[]{1, 2, 3})} → {@code id IN (?, ?, ?)}</li>
     * <li>{@code appendIn("id IN (?)", new long[]{1, 2, 3})} → {@code id IN (?, ?, ?)}</li>
     * </ul>
     *
     * @param sql 단일 '?' 플레이스홀더가 포함된 SQL 구문 조각
     * @param parameters IN 절에 들어갈 값 목록
     * @return 체이닝을 위한 Sql 인스턴스
     * @throws IllegalArgumentException 파라미터가 비어있는 경우 발생
     */
    public Sql appendIn(String sql, Object... parameters) {
        ensureNotExecuted();
        Object[] actualParams = normalizeArrayParams(parameters);

        if (actualParams.length == 0) {
            throw new IllegalArgumentException("appendIn requires at least one parameter");
        }

        String placeholders = String.join(", ", Collections.nCopies(actualParams.length, "?"));
        String modifiedSql = sql.replaceFirst("\\?", placeholders);

        append(modifiedSql);
        Collections.addAll(params, actualParams);
        return this;
    }

    /**
     * 원시 타입 배열(int[], long[]) 및 Object[]를 Object[]로 정규화함.
     */
    private Object[] normalizeArrayParams(Object[] parameters) {
        if (parameters == null || parameters.length == 0) {
            return new Object[0];
        }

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

    // ==================== Execution Methods ====================

    /**
     * INSERT 문을 실행하고 생성된 기본 키(PK)를 반환함.
     *
     * @return 자동 생성된 ID (생성되지 않은 경우 0)
     * @throws SimpleDbException.SqlExecutionException 실행 실패 시 발생
     */
    public long insert() {
        return execute(pstmt -> {
            pstmt.executeUpdate();
            try (ResultSet rs = pstmt.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }, true);
    }

    /**
     * UPDATE 문을 실행하고 영향을 받은 행(Row)의 수를 반환함.
     *
     * @return 업데이트된 행의 수
     * @throws SimpleDbException.SqlExecutionException 실행 실패 시 발생
     */
    public int update() {
        return execute(PreparedStatement::executeUpdate, false);
    }

    /**
     * DELETE 문을 실행하고 영향을 받은 행(Row)의 수를 반환함.
     *
     * @return 삭제된 행의 수
     * @throws SimpleDbException.SqlExecutionException 실행 실패 시 발생
     */
    public int delete() {
        return update();
    }

    // ==================== Selection Methods ====================

    /**
     * SELECT 쿼리를 실행하고 모든 행을 Map 리스트로 반환함.
     * 각 Map은 컬럼명을 키로, 컬럼 값을 값으로 가짐.
     *
     * <p>타입 변환:
     * <ul>
     * <li>BIT(1) → Boolean</li>
     * <li>DATETIME/TIMESTAMP → LocalDateTime</li>
     * <li>숫자형 → Long/Integer 등</li>
     * </ul>
     *
     * @return 행 리스트 (null 아님, 비어있을 수 있음)
     * @throws SimpleDbException.SqlExecutionException 쿼리 실행 실패 시 발생
     */
    public List<Map<String, Object>> selectRows() {
        return executeQuery(rs -> {
            List<Map<String, Object>> rows = new ArrayList<>();
            ResultSetMetaData metaData = rs.getMetaData();
            int columnCount = metaData.getColumnCount();
            String[] columnNames = getColumnNames(metaData, columnCount);

            while (rs.next()) {
                rows.add(mapRow(rs, metaData, columnNames));
            }
            return rows;
        });
    }

    /**
     * SELECT 쿼리를 실행하고 첫 번째 행을 Map으로 반환함.
     *
     * @return 첫 번째 행 데이터, 결과가 없으면 null
     * @throws SimpleDbException.SqlExecutionException 쿼리 실행 실패 시 발생
     */
    public Map<String, Object> selectRow() {
        return executeQuery(rs -> {
            if (rs.next()) {
                ResultSetMetaData metaData = rs.getMetaData();
                int columnCount = metaData.getColumnCount();
                String[] columnNames = getColumnNames(metaData, columnCount);
                return mapRow(rs, metaData, columnNames);
            }
            return null;
        });
    }

    /**
     * SELECT 쿼리를 실행하고 모든 행을 Jackson을 사용하여 POJO 리스트로 매핑함.
     *
     * <p>POJO 클래스 요구사항:
     * <ul>
     * <li>기본 생성자(No-arg constructor) 필요</li>
     * <li>Getter/Setter 또는 public 필드</li>
     * <li>컬럼명과 일치하는 필드명 (대소문자 구분 없음, 카멜케이스 지원)</li>
     * </ul>
     *
     * @param <T> POJO 타입
     * @param clazz 매핑할 클래스
     * @return 매핑된 객체 리스트 (null 아님, 비어있을 수 있음)
     * @throws SimpleDbException.SqlExecutionException 쿼리 또는 매핑 실패 시 발생
     */
    public <T> List<T> selectRows(Class<T> clazz) {
        Objects.requireNonNull(clazz, "clazz cannot be null");
        return selectRows().stream()
                .map(row -> objectMapper.convertValue(row, clazz))
                .collect(Collectors.toList());
    }

    /**
     * SELECT 쿼리를 실행하고 첫 번째 행을 Jackson을 사용하여 POJO로 매핑함.
     *
     * @param <T> POJO 타입
     * @param clazz 매핑할 클래스
     * @return 매핑된 객체, 결과가 없으면 null
     * @throws SimpleDbException.SqlExecutionException 쿼리 또는 매핑 실패 시 발생
     */
    public <T> T selectRow(Class<T> clazz) {
        Objects.requireNonNull(clazz, "clazz cannot be null");
        Map<String, Object> row = selectRow();
        return row == null ? null : objectMapper.convertValue(row, clazz);
    }

    /**
     * 단일 LocalDateTime 값을 반환하는 SELECT 쿼리를 실행함.
     * 예: {@code SELECT NOW()}, {@code SELECT created_date FROM ...}
     *
     * @return 날짜/시간 값, 결과가 없으면 null
     */
    public LocalDateTime selectDatetime() {
        return selectScalar(rs -> rs.getObject(1, LocalDateTime.class));
    }

    /**
     * 단일 Long 값을 반환하는 SELECT 쿼리를 실행함.
     * 예: {@code SELECT COUNT(*)}, {@code SELECT id FROM ...}
     *
     * @return Long 값, 결과가 없으면 null
     */
    public Long selectLong() {
        return selectScalar(rs -> {
            long value = rs.getLong(1);
            return rs.wasNull() ? null : value;
        });
    }

    /**
     * Long 값 리스트를 반환하는 SELECT 쿼리를 실행함.
     * 예: {@code SELECT id FROM ...}
     *
     * @return Long 값 리스트 (null 아님, 비어있을 수 있음)
     */
    public List<Long> selectLongs() {
        return executeQuery(rs -> {
            List<Long> result = new ArrayList<>();
            while (rs.next()) {
                result.add(rs.getLong(1));
            }
            return result;
        });
    }

    /**
     * 단일 String 값을 반환하는 SELECT 쿼리를 실행함.
     *
     * @return 문자열 값, 결과가 없거나 NULL이면 null
     */
    public String selectString() {
        return selectScalar(rs -> rs.getString(1));
    }

    /**
     * 단일 Boolean 값을 반환하는 SELECT 쿼리를 실행함.
     * 다양한 SQL 타입(BIT, TINYINT, BOOLEAN, 숫자 비교)을 처리함.
     *
     * <p>타입 변환:
     * <ul>
     * <li>0 / false → false</li>
     * <li>1 / true → true</li>
     * <li>0이 아닌 숫자 → true</li>
     * </ul>
     *
     * @return Boolean 값, 결과가 없으면 null
     */
    public Boolean selectBoolean() {
        return selectScalar(this::parseBooleanFromResultSet);
    }

    // ==================== Helper Methods ====================

    /**
     * PreparedStatement 생명주기 및 오류 처리를 담당하는 일반 실행 래퍼.
     */
    @SneakyThrows
    private <T> T execute(StatementExecutor<T> executor, boolean returnGeneratedKeys) {
        ensureNotExecuted();
        validateSql();
        logDebug();

        String sql = sqlBuilder.toString();
        int autoGeneratedKeys = returnGeneratedKeys ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS;

        try (PreparedStatement pstmt = connection.prepareStatement(sql, autoGeneratedKeys)) {
            setParameters(pstmt);
            T result = executor.execute(pstmt);
            executed = true;
            return result;
        } catch (SQLException e) {
            throw new SimpleDbException.SqlExecutionException("SQL execution failed", sql, e);
        }
    }

    /**
     * SELECT 쿼리 실행을 위한 일반 래퍼.
     */
    @SneakyThrows
    private <T> T executeQuery(ResultSetExtractor<T> extractor) {
        ensureNotExecuted();
        validateSql();
        logDebug();

        String sql = sqlBuilder.toString();

        try (PreparedStatement pstmt = connection.prepareStatement(sql)) {
            setParameters(pstmt);
            try (ResultSet rs = pstmt.executeQuery()) {
                T result = extractor.extract(rs);
                executed = true;
                return result;
            }
        } catch (SQLException e) {
            throw new SimpleDbException.SqlExecutionException("Query execution failed", sql, e);
        }
    }

    /**
     * 단일 값 반환 SELECT 쿼리를 위한 헬퍼.
     */
    private <T> T selectScalar(ScalarExtractor<T> extractor) {
        return executeQuery(rs -> rs.next() ? extractor.extract(rs) : null);
    }

    /**
     * 성능 최적화를 위해 메타데이터에서 컬럼명을 추출하여 캐싱함.
     */
    @SneakyThrows
    private String[] getColumnNames(ResultSetMetaData metaData, int columnCount) {
        String[] columnNames = new String[columnCount];
        for (int i = 0; i < columnCount; i++) {
            columnNames[i] = metaData.getColumnName(i + 1);
        }
        return columnNames;
    }

    /**
     * ResultSet의 현재 행을 Map으로 변환함. (타입 변환 처리 포함)
     */
    @SneakyThrows
    private Map<String, Object> mapRow(ResultSet rs, ResultSetMetaData metaData, String[] columnNames) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < columnNames.length; i++) {
            String columnName = columnNames[i];
            int columnIndex = i + 1;
            Object value = rs.getObject(columnIndex);

            // MySQL BIT(1) 타입을 Boolean으로 변환
            if (value instanceof byte[] && metaData.getColumnType(columnIndex) == Types.BIT) {
                byte[] bytes = (byte[]) value;
                value = bytes.length > 0 && bytes[0] != 0;
            }

            row.put(columnName, value);
        }
        return row;
    }

    /**
     * ResultSet에서 다양한 타입을 Boolean으로 파싱함.
     */
    @SneakyThrows
    private Boolean parseBooleanFromResultSet(ResultSet rs) {
        Object value = rs.getObject(1);
        if (value == null) return null;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof byte[]) {
            byte[] bytes = (byte[]) value;
            return bytes.length > 0 && bytes[0] != 0;
        }
        if (value instanceof String) return Boolean.parseBoolean((String) value);
        return false;
    }

    /**
     * PreparedStatement에 파라미터를 순서대로 바인딩함.
     */
    @SneakyThrows
    private void setParameters(PreparedStatement pstmt) {
        for (int i = 0; i < params.size(); i++) {
            pstmt.setObject(i + 1, params.get(i));
        }
    }

    /**
     * 개발 모드(devMode) 활성화 시 SQL 및 파라미터를 로그로 출력함.
     */
    private void logDebug() {
        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql());
        }
    }

    /**
     * 디버깅을 위해 파라미터가 포함된 SQL을 재구성함.
     * Matcher.quoteReplacement를 사용하여 정규식 주입을 방지함.
     */
    private String buildRawSql() {
        String sql = sqlBuilder.toString();
        for (Object param : params) {
            String value;
            if (param == null) {
                value = "NULL";
            } else if (param instanceof String) {
                value = "'" + param + "'";
            } else if (param instanceof Boolean) {
                value = (Boolean) param ? "1" : "0";
            } else {
                value = String.valueOf(param);
            }
            sql = sql.replaceFirst("\\?", Matcher.quoteReplacement(value));
        }
        return sql;
    }

    /**
     * 실행 전 SQL이 비어있지 않은지 검증함.
     */
    private void validateSql() {
        if (sqlBuilder.length() == 0) {
            throw new IllegalStateException(EMPTY_SQL_ERROR);
        }
    }

    /**
     * 실행 후 Sql 인스턴스의 재사용을 방지함.
     */
    private void ensureNotExecuted() {
        if (executed) {
            throw new IllegalStateException(
                    "Sql instance already executed. Create a new instance via db.genSql()");
        }
    }

    // ==================== Functional Interfaces ====================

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

    // ==================== Package-Private Getters (for testing) ====================

    String getSql() {
        return sqlBuilder.toString();
    }

    List<Object> getParams() {
        return Collections.unmodifiableList(params);
    }
}