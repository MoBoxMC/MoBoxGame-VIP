package org.moboxmc.MoBoxGame.VIP.Database;

import org.moboxmc.MoBoxGame.VIP.Config.DatabaseSettings;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轻量固定上限 JDBC 连接池。
 *
 * <p>VIP 插件只执行短 SQL，使用自身连接池可以避免引入大型连接池依赖，
 * 同时保证每个 Spigot 实例的连接数有明确上限。</p>
 */
public final class JdbcConnectionPool {
    private final DatabaseSettings settings;
    private final BlockingQueue<Connection> idle;
    private final AtomicInteger total;
    private volatile boolean closed;

    public JdbcConnectionPool(DatabaseSettings settings) {
        this.settings = settings;
        this.idle = new LinkedBlockingQueue<Connection>();
        this.total = new AtomicInteger();
        this.closed = false;
    }

    public void loadDriver() throws ClassNotFoundException {
        Class.forName("com.mysql.jdbc.Driver");
    }

    public Connection borrow() throws SQLException {
        long deadline = System.currentTimeMillis() + settings.getBorrowTimeoutMillis();
        while (true) {
            if (closed) {
                throw new SQLException("连接池已关闭");
            }
            Connection idleConnection = idle.poll();
            if (idleConnection != null) {
                if (!idleConnection.isClosed()) {
                    return idleConnection;
                }
                total.decrementAndGet();
                closeQuietly(idleConnection);
                continue;
            }

            if (total.incrementAndGet() <= settings.getPoolMaxSize()) {
                try {
                    return DriverManager.getConnection(buildUrl(),buildProperties());
                } catch (SQLException e) {
                    total.decrementAndGet();
                    throw e;
                }
            }
            total.decrementAndGet();

            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0L) {
                throw new SQLException("等待 MySQL 连接超时，连接池上限 " + settings.getPoolMaxSize());
            }
            try {
                Connection waited = idle.poll(remaining,TimeUnit.MILLISECONDS);
                if (waited != null) {
                    if (!waited.isClosed()) {
                        return waited;
                    }
                    total.decrementAndGet();
                    closeQuietly(waited);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SQLException("等待 MySQL 连接被中断",e);
            }
        }
    }

    public void release(Connection connection) {
        if (connection == null) {
            return;
        }
        boolean reusable = !closed;
        if (reusable) {
            try {
                reusable = !connection.isClosed() && connection.getAutoCommit();
            } catch (SQLException ignored) {
                reusable = false;
            }
        }
        if (reusable && idle.offer(connection)) {
            return;
        }
        closeQuietly(connection);
        total.decrementAndGet();
    }

    private String buildUrl() {
        StringBuilder url = new StringBuilder();
        url.append("jdbc:mysql://").append(settings.getHost()).append(':').append(settings.getPort())
                .append('/').append(settings.getDatabase())
                .append("?useUnicode=").append(settings.isUseUnicode())
                .append("&characterEncoding=").append(settings.getCharacterEncoding())
                .append("&useSSL=").append(settings.isUseSsl())
                .append("&connectTimeout=").append(settings.getConnectTimeoutMillis())
                .append("&socketTimeout=").append(settings.getSocketTimeoutMillis());
        if (settings.getServerTimezone() != null && !settings.getServerTimezone().trim().isEmpty()) {
            url.append("&serverTimezone=").append(settings.getServerTimezone().trim());
        }
        return url.toString();
    }

    private Properties buildProperties() {
        Properties properties = new Properties();
        properties.setProperty("user",settings.getUsername());
        properties.setProperty("password",settings.getPassword());
        return properties;
    }

    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        List<Connection> pending = new ArrayList<Connection>();
        idle.drainTo(pending);
        for (Connection connection : pending) {
            closeQuietly(connection);
            total.decrementAndGet();
        }
    }

    private void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            //关闭失败不覆盖调用方异常
        }
    }
}