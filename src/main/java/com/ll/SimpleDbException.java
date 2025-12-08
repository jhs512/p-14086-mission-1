package com.ll;

/**
 * SimpleDb 관련 모든 오류의 최상위 언체크(Runtime) 예외 클래스.
 * SQLException을 래핑하여 더 구체적이고 명확한 오류 문맥을 제공함.
 */
public class SimpleDbException extends RuntimeException {
    public SimpleDbException(String message) {
        super(message);
    }

    public SimpleDbException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * 데이터베이스 연결 관련 오류 (연결 실패, 연결 유실 등).
     */
    public static class ConnectionException extends SimpleDbException {
        public ConnectionException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 트랜잭션 처리 관련 오류 (커밋 또는 롤백 실패).
     */
    public static class TransactionException extends SimpleDbException {
        public TransactionException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * SQL 쿼리 실행 중 발생하는 오류 (문법 오류, 제약 조건 위반 등).
     */
    public static class SqlExecutionException extends SimpleDbException {
        private final String sql;

        public SqlExecutionException(String message, String sql, Throwable cause) {
            super(message + " | SQL: " + sql, cause);
            this.sql = sql;
        }

        public String getSql() {
            return sql;
        }
    }
}