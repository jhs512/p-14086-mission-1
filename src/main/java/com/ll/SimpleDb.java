package com.ll;

import lombok.Setter;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Lightweight JDBC wrapper handling thread-local connection management
 * and transaction scoping.
 */
public class SimpleDb {
    private final String host;
    private final String username;
    private final String password;
    private final String database;

    @Setter
    private boolean devMode = false;

    // Ensures thread safety by isolating connections per thread
    private final ThreadLocal<Connection> connectionThreadLocal = new ThreadLocal<>();

    public SimpleDb(String host, String username, String password, String database) {
        this.host = host;
        this.username = username;
        this.password = password;
        this.database = database;
    }

    /**
     * Retrieves or creates a connection for the current thread.
     * Reconnects automatically if the existing connection is closed.
     */
    private Connection getConnection() {
        Connection connection = connectionThreadLocal.get();

        try {
            if (connection == null || connection.isClosed()) {
                String url = String.format("jdbc:mysql://%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                        host, database);
                connection = DriverManager.getConnection(url, username, password);
                connectionThreadLocal.set(connection);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Database connection failed", e);
        }

        return connection;
    }

    /**
     * Closes the current thread's connection and cleans up resources.
     * Must be called to prevent memory leaks in the ThreadLocal map.
     */
    public void close() {
        Connection connection = connectionThreadLocal.get();
        if (connection != null) {
            try {
                if (!connection.isClosed()) {
                    connection.close();
                }
            } catch (SQLException e) {
                throw new RuntimeException("Failed to close connection", e);
            } finally {
                connectionThreadLocal.remove();
            }
        }
    }

    /**
     * Convenience method to execute a DML statement (INSERT/UPDATE/DELETE) directly.
     */
    public void run(String sql, Object... params) {
        genSql().append(sql, params).update();
    }

    /**
     * Creates a new Sql builder instance bound to the current connection.
     */
    public Sql genSql() {
        return new Sql(getConnection(), devMode);
    }

    /**
     * Begins a transaction by disabling auto-commit.
     */
    public void startTransaction() {
        try {
            getConnection().setAutoCommit(false);
        } catch (SQLException e) {
            throw new RuntimeException("Transaction start failed", e);
        }
    }

    /**
     * Commits the current transaction and restores auto-commit mode.
     */
    public void commit() {
        try {
            Connection conn = getConnection();
            conn.commit();
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new RuntimeException("Transaction commit failed", e);
        }
    }

    /**
     * Rolls back the current transaction and restores auto-commit mode.
     */
    public void rollback() {
        try {
            Connection conn = getConnection();
            conn.rollback();
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            throw new RuntimeException("Transaction rollback failed", e);
        }
    }
}