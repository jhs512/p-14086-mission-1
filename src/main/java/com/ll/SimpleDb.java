package com.ll;

import com.ll.SimpleDbException.ConnectionException;
import com.ll.SimpleDbException.TransactionException;
import lombok.Setter;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Function;

/**
 * 스레드 안전한 연결 관리, 트랜잭션 제어 및 유연한 SQL 구성을 지원하는 경량 JDBC 래퍼.
 *
 * <p>스레드 안전성(Thread Safety): {@code ThreadLocal}을 사용하여 스레드별로 독립적인 연결을 유지함.
 * 연결은 지연 초기화(Lazy Initialization)되며, 사용 후 {@link #close()}를 통해 명시적으로 종료해야 함.
 *
 * <p>사용 예시:
 * <pre>{@code
 * SimpleDb db = new SimpleDb("localhost", "root", "password", "mydb");
 * db.setDevMode(true);
 *
 * long id = db.genSql()
 * .append("INSERT INTO users (name, email) VALUES (?, ?)", "John", "john@example.com")
 * .insert();
 *
 * db.close();
 * }</pre>
 */
public class SimpleDb implements AutoCloseable {
    private static final String JDBC_URL_TEMPLATE =
            "jdbc:mysql://%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&rewriteBatchedStatements=true";
    private static final int CONNECTION_VALIDATION_TIMEOUT = 3; // 초 단위

    private final String host;
    private final String username;
    private final String password;
    private final String database;
    private final String jdbcUrl;

    @Setter
    private boolean devMode = false;

    private final ThreadLocal<Connection> connectionThreadLocal = ThreadLocal.withInitial(() -> null);

    /**
     * 지정된 파라미터로 SimpleDb 인스턴스 생성.
     *
     * @param host 데이터베이스 호스트 (예: "localhost", "127.0.0.1:3307")
     * @param username 데이터베이스 사용자명
     * @param password 데이터베이스 비밀번호
     * @param database 데이터베이스명
     * @throws NullPointerException 파라미터가 null일 경우 발생
     */
    public SimpleDb(String host, String username, String password, String database) {
        this.host = Objects.requireNonNull(host, "host cannot be null");
        this.username = Objects.requireNonNull(username, "username cannot be null");
        this.password = Objects.requireNonNull(password, "password cannot be null");
        this.database = Objects.requireNonNull(database, "database cannot be null");
        this.jdbcUrl = String.format(JDBC_URL_TEMPLATE, host, database);
    }

    /**
     * 옵션 설정을 지원하는 SimpleDb 빌더 클래스.
     */
    public static class Builder {
        private final String host;
        private final String username;
        private final String password;
        private final String database;
        private boolean devMode = false;

        public Builder(String host, String username, String password, String database) {
            this.host = host;
            this.username = username;
            this.password = password;
            this.database = database;
        }

        public Builder devMode(boolean devMode) {
            this.devMode = devMode;
            return this;
        }

        public SimpleDb build() {
            SimpleDb db = new SimpleDb(host, username, password, database);
            db.setDevMode(devMode);
            return db;
        }
    }

    public static Builder builder(String host, String username, String password, String database) {
        return new Builder(host, username, password, database);
    }

    /**
     * 현재 스레드에 할당된 DB 연결 객체 조회.
     * 연결이 없거나 닫힌 경우(또는 유효하지 않은 경우) 자동으로 재연결 수행.
     *
     * @return 유효한 데이터베이스 연결 객체
     * @throws SimpleDbException.ConnectionException 연결 실패 시 발생
     */
    private Connection getConnection() {
        Connection connection = connectionThreadLocal.get();

        try {
            if (connection == null || connection.isClosed() || !connection.isValid(CONNECTION_VALIDATION_TIMEOUT)) {
                connection = DriverManager.getConnection(jdbcUrl, username, password);
                connectionThreadLocal.set(connection);
            }
        } catch (SQLException e) {
            throw new SimpleDbException.ConnectionException(
                    "Failed to establish database connection to " + database + "@" + host, e);
        }

        return connection;
    }

    /**
     * 현재 스레드의 DB 연결 종료 및 리소스 해제.
     * ThreadLocal 초기화를 포함하여 스레드 풀 환경에서의 메모리 누수 방지.
     */
    @Override
    public void close() {
        Connection connection = connectionThreadLocal.get();
        if (connection != null) {
            try {
                if (!connection.isClosed()) {
                    connection.close();
                }
            } catch (SQLException e) {
                throw new SimpleDbException.ConnectionException("Failed to close connection", e);
            } finally {
                connectionThreadLocal.remove();
            }
        }
    }

    /**
     * 단일 SQL 문(INSERT, UPDATE, DELETE) 즉시 실행.
     *
     * @param sql 실행할 SQL 쿼리 (Placeholder '?' 포함 가능)
     * @param params 바인딩할 파라미터 목록
     */
    public void run(String sql, Object... params) {
        genSql().append(sql, params).update();
    }

    /**
     * 현재 연결을 사용하는 {@link Sql} 빌더 인스턴스 생성.
     *
     * @return 새로운 Sql 빌더 객체
     */
    public Sql genSql() {
        return new Sql(getConnection(), devMode);
    }

    // ==================== Transaction Management ====================

    /**
     * 트랜잭션 시작 (Auto-commit 비활성화).
     * 반드시 이후에 {@link #commit()} 또는 {@link #rollback()}을 호출해야 함.
     *
     * @throws SimpleDbException.TransactionException 트랜잭션 시작 실패 시 발생
     */
    public void startTransaction() {
        try {
            getConnection().setAutoCommit(false);
        } catch (SQLException e) {
            throw new SimpleDbException.TransactionException("Failed to start transaction", e);
        }
    }

    /**
     * 트랜잭션 커밋 및 Auto-commit 모드 복구.
     *
     * @throws SimpleDbException.TransactionException 커밋 실패 시 발생
     */
    public void commit() {
        try {
            Connection conn = getConnection();
            conn.commit();
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new SimpleDbException.TransactionException("Failed to commit transaction", e);
        }
    }

    /**
     * 트랜잭션 롤백 및 Auto-commit 모드 복구.
     *
     * @throws SimpleDbException.TransactionException 롤백 실패 시 발생
     */
    public void rollback() {
        try {
            Connection conn = getConnection();
            conn.rollback();
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new SimpleDbException.TransactionException("Failed to rollback transaction", e);
        }
    }

    /**
     * 트랜잭션 범위 내에서 로직 실행.
     * 실행 성공 시 자동 커밋, 예외 발생 시 자동 롤백 수행.
     *
     * <p>예시:
     * <pre>{@code
     * db.executeInTransaction(() -> {
     * db.run("INSERT INTO users (name) VALUES (?)", "Alice");
     * db.run("INSERT INTO orders (user_id) VALUES (?)", 123);
     * });
     * }</pre>
     *
     * @param block 트랜잭션 내에서 실행할 코드 블록
     * @throws SimpleDbException 트랜잭션 처리 중 오류 발생 시
     */
    public void executeInTransaction(Runnable block) {
        startTransaction();
        try {
            block.run();
            commit();
        } catch (Exception e) {
            rollback();
            throw e;
        }
    }

    /**
     * 트랜잭션 범위 내에서 함수 실행 및 결과 반환.
     * 실행 성공 시 자동 커밋, 예외 발생 시 자동 롤백 수행.
     *
     * @param <T> 반환 타입
     * @param function 트랜잭션 내에서 실행할 함수
     * @return 함수 실행 결과
     */
    public <T> T executeInTransaction(Function<SimpleDb, T> function) {
        startTransaction();
        try {
            T result = function.apply(this);
            commit();
            return result;
        } catch (Exception e) {
            rollback();
            throw e;
        }
    }

    // ==================== Getters ====================

    public String getHost() {
        return host;
    }

    public String getDatabase() {
        return database;
    }

    public boolean isDevMode() {
        return devMode;
    }

    /**
     * 현재 스레드에 활성화된 연결이 존재하는지 확인.
     */
    public boolean hasActiveConnection() {
        Connection conn = connectionThreadLocal.get();
        if (conn == null) return false;
        try {
            return !conn.isClosed();
        } catch (SQLException e) {
            return false;
        }
    }
}