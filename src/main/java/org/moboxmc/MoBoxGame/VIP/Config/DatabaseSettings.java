package org.moboxmc.MoBoxGame.VIP.Config;

import org.moboxmc.MoBoxGame.Lib.Config.Config;

import java.util.Objects;

/**
 * MySQL 配置快照。数据库连接项变更需要重启插件。
 */
public final class DatabaseSettings {
    private final String host;
    private final int port;
    private final String database;
    private final String username;
    private final String password;
    private final String tablePrefix;
    private final int poolMaxSize;
    private final int borrowTimeoutMillis;
    private final int connectTimeoutMillis;
    private final int socketTimeoutMillis;
    private final boolean autoCreateTables;
    private final boolean useSsl;
    private final boolean useUnicode;
    private final String characterEncoding;
    private final String serverTimezone;

    private DatabaseSettings(String host, int port, String database, String username, String password,
                             String tablePrefix, int poolMaxSize, int borrowTimeoutMillis,
                             int connectTimeoutMillis, int socketTimeoutMillis,
                             boolean autoCreateTables, boolean useSsl, boolean useUnicode,
                             String characterEncoding, String serverTimezone) {
        this.host = host;
        this.port = port;
        this.database = database;
        this.username = username;
        this.password = password;
        this.tablePrefix = tablePrefix;
        this.poolMaxSize = poolMaxSize;
        this.borrowTimeoutMillis = borrowTimeoutMillis;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.socketTimeoutMillis = socketTimeoutMillis;
        this.autoCreateTables = autoCreateTables;
        this.useSsl = useSsl;
        this.useUnicode = useUnicode;
        this.characterEncoding = characterEncoding;
        this.serverTimezone = serverTimezone;
    }

    public static DatabaseSettings fromConfig(Config config) {
        String host = config.getString("host","127.0.0.1").trim();
        int port = config.getInt("port",3306);
        String database = config.getString("database","moboxgame").trim();
        String username = config.getString("username","root");
        String password = config.getString("password","");
        String tablePrefix = config.getString("table-prefix","mg_").trim();
        int poolMaxSize = config.getInt("pool.max-size",8);
        int borrowTimeout = config.getInt("pool.borrow-timeout-millis",5000);
        int connectTimeout = config.getInt("pool.connection-timeout-millis",5000);
        int socketTimeout = config.getInt("pool.socket-timeout-millis",10000);

        if (host.isEmpty() || host.contains("/") || host.contains("?") || host.contains(";")) {
            throw new IllegalArgumentException("mysql.host 配置无效");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("mysql.port 必须在 1-65535 之间");
        }
        if (database.isEmpty() || !database.matches("[A-Za-z0-9_$-]+")) {
            throw new IllegalArgumentException("mysql.database 只能包含字母、数字、下划线、美元符号和短横线");
        }
        if (!tablePrefix.matches("[A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("mysql.table-prefix 只能包含字母、数字和下划线");
        }
        if (poolMaxSize < 1 || poolMaxSize > 64) {
            throw new IllegalArgumentException("mysql.pool.max-size 必须在 1-64 之间");
        }
        if (borrowTimeout < 100 || connectTimeout < 100 || socketTimeout < 100) {
            throw new IllegalArgumentException("MySQL 超时时间必须至少为 100 毫秒");
        }
        String characterEncoding = config.getString("properties.character-encoding","utf8").trim();
        String serverTimezone = config.getString("properties.server-timezone","").trim();
        if (!characterEncoding.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("mysql.properties.character-encoding 配置无效");
        }
        if (!serverTimezone.isEmpty() && !serverTimezone.matches("[A-Za-z0-9_+\\-/:]+")) {
            throw new IllegalArgumentException("mysql.properties.server-timezone 配置无效");
        }

        return new DatabaseSettings(
                host,port,database,username,password,tablePrefix,poolMaxSize,
                borrowTimeout,connectTimeout,socketTimeout,
                config.getBoolean("auto-create-tables",true),
                config.getBoolean("properties.use-ssl",false),
                config.getBoolean("properties.use-unicode",true),
                characterEncoding,
                serverTimezone
        );
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getDatabase() {
        return database;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public String getTablePrefix() {
        return tablePrefix;
    }

    public int getPoolMaxSize() {
        return poolMaxSize;
    }

    public int getBorrowTimeoutMillis() {
        return borrowTimeoutMillis;
    }

    public int getConnectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public int getSocketTimeoutMillis() {
        return socketTimeoutMillis;
    }

    public boolean isAutoCreateTables() {
        return autoCreateTables;
    }

    public boolean isUseSsl() {
        return useSsl;
    }

    public boolean isUseUnicode() {
        return useUnicode;
    }

    public String getCharacterEncoding() {
        return characterEncoding;
    }

    public String getServerTimezone() {
        return serverTimezone;
    }

    public String getProfileTable() {
        return tablePrefix + "player_profile";
    }

    public String getAccountTable() {
        return tablePrefix + "vip_account";
    }

    public String getBalanceTable() {
        return tablePrefix + "vip_balance";
    }

    public String getDurationAuditTable() {
        return tablePrefix + "vip_duration_audit";
    }

    public String getGrantTable() {
        return tablePrefix + "vip_grant";
    }

    public String getDailyRewardTable() {
        return tablePrefix + "vip_daily_reward";
    }

    public String getAuditTable() {
        return tablePrefix + "vip_audit_log";
    }

    public String connectionFingerprint() {
        return host + "|" + port + "|" + database + "|" + username + "|"
                + tablePrefix + "|" + poolMaxSize + "|" + borrowTimeoutMillis + "|"
                + connectTimeoutMillis + "|" + socketTimeoutMillis + "|" + autoCreateTables
                + "|" + useSsl + "|" + useUnicode + "|" + characterEncoding + "|"
                + serverTimezone + "|" + Objects.hash(password);
    }
}