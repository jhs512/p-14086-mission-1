package com.ll;

import lombok.Setter; // Lombok 사용 시 코드 간결화

import java.sql.*;
import java.util.regex.Matcher;

public class SimpleDb {
    private final String host;
    private final String username;
    private final String password;
    private final String database;

    @Setter
    private boolean devMode = false;

    private final ThreadLocal<Connection> connectionThreadLocal = new ThreadLocal<>();

    public SimpleDb(String host, String username, String password, String database) {
        this.host = host;
        this.username = username;
        this.password = password;
        this.database = database;
    }

    private Connection getConnection() {
        Connection connection = connectionThreadLocal.get();

        try {
            // 리팩토링 1: 커넥션이 null이거나 닫혀있다면 새로 생성
            if (connection == null || connection.isClosed()) {
                String url = String.format("jdbc:mysql://%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                        host, database);
                connection = DriverManager.getConnection(url, username, password);
                connectionThreadLocal.set(connection);
            }
        } catch (SQLException e) {
            throw new RuntimeException("데이터베이스 연결 실패", e);
        }

        return connection;
    }

    public void close() {
        Connection connection = connectionThreadLocal.get();
        if (connection != null) {
            try {
                // 이미 닫혀있지 않은 경우에만 close 호출
                if (!connection.isClosed()) {
                    connection.close();
                }
            } catch (SQLException e) {
                throw new RuntimeException("커넥션 종료 중 오류 발생", e);
            } finally {
                // ThreadLocal 정리는 반드시 수행
                connectionThreadLocal.remove();
            }
        }
    }

    public void run(String sql, Object... params) {
        if (devMode) {
            System.out.println("== rawSql ==");
            System.out.println(buildRawSql(sql, params));
        }

        try (PreparedStatement pstmt = getConnection().prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                pstmt.setObject(i + 1, params[i]);
            }
            pstmt.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public Sql genSql() {
        return new Sql(getConnection(), devMode);
    }

    // 리팩토링 2: Sql.java와 동일하게 정규식 안전성 확보
    private String buildRawSql(String sql, Object... params) {
        String result = sql;
        for (Object param : params) {
            String value;
            if (param instanceof String) {
                value = "'" + param + "'";
            } else if (param instanceof Boolean) {
                value = (Boolean) param ? "1" : "0";
            } else {
                value = String.valueOf(param);
            }
            // Matcher.quoteReplacement를 사용하여 특수문자 이스케이프 처리
            result = result.replaceFirst("\\?", Matcher.quoteReplacement(value));
        }
        return result;
    }

    public void startTransaction() {
        try {
            getConnection().setAutoCommit(false);
        } catch (SQLException e) {
            throw new RuntimeException("트랜잭션 시작 실패", e);
        }
    }

    public void commit() {
        try {
            Connection conn = getConnection();
            conn.commit();
            // 리팩토링 3: 커밋 후 자동 커밋 모드로 복구
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new RuntimeException("트랜잭션 커밋 실패", e);
        }
    }

    public void rollback() {
        try {
            Connection conn = getConnection();
            conn.rollback();
            // 리팩토링 3: 롤백 후 자동 커밋 모드로 복구
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new RuntimeException("트랜잭션 롤백 실패", e);
        }
    }
}