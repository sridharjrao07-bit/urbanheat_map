package com.uhims.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Owns the small, process-wide pool used by the desktop application's DAOs. */
public final class DatabaseConnection {
  private static final Object LOCK = new Object();
  private static HikariDataSource dataSource;

  private DatabaseConnection() {}

  public static Connection open() throws SQLException {
    return pool().getConnection();
  }

  public static void shutdown() {
    synchronized (LOCK) {
      if (dataSource != null) {
        dataSource.close();
        dataSource = null;
      }
    }
  }

  private static HikariDataSource pool() throws SQLException {
    synchronized (LOCK) {
      if (dataSource == null || dataSource.isClosed()) {
        dataSource = createPool();
      }
      return dataSource;
    }
  }

  private static HikariDataSource createPool() throws SQLException {
    Properties properties = loadProperties();
    Map<String, String> dotEnv = loadDotEnv(Path.of(".env"));
    String url = resolve("SUPABASE_DB_URL", dotEnv, properties);
    String user = resolve("SUPABASE_DB_USER", dotEnv, properties);
    String password = resolve("SUPABASE_DB_PASSWORD", dotEnv, properties);
    if (url == null || user == null || password == null) {
      throw new SQLException(
          "Configure the Supabase database URL, user, and password (Session Pooler, port 5432, sslmode=require).");
    }
    if (!url.contains("sslmode=")) url += (url.contains("?") ? "&" : "?") + "sslmode=require";

    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(url);
    config.setUsername(user);
    config.setPassword(password);
    config.setPoolName("uhims-supabase");
    config.setConnectionInitSql("SET search_path TO public, extensions");
    config.setMaximumPoolSize(3);
    config.setMinimumIdle(1);
    config.setConnectionTimeout(10_000);
    config.setValidationTimeout(5_000);
    config.setMaxLifetime(1_500_000);
    config.setKeepaliveTime(60_000);
    config.setInitializationFailTimeout(-1);
    return new HikariDataSource(config);
  }

  private static Properties loadProperties() throws SQLException {
    Properties properties = new Properties();
    try (InputStream input =
        DatabaseConnection.class.getClassLoader().getResourceAsStream("config.properties")) {
      if (input != null) properties.load(input);
      return properties;
    } catch (IOException e) {
      throw new SQLException("Could not read application database configuration.", e);
    }
  }

  private static String resolve(String key, Map<String, String> dotEnv, Properties properties) {
    String value = System.getenv(key);
    if (value != null && !value.isBlank()) return value;
    value = dotEnv.get(key);
    if (value != null && !value.isBlank()) return value;
    value = properties.getProperty(key);
    return value == null || value.isBlank() ? null : value;
  }

  private static Map<String, String> loadDotEnv(Path path) throws SQLException {
    Map<String, String> values = new HashMap<>();
    if (!Files.isRegularFile(path)) return values;
    try {
      for (String raw : Files.readAllLines(path)) {
        String line = raw.strip();
        if (line.isEmpty() || line.startsWith("#")) continue;
        if (line.startsWith("export ")) line = line.substring(7).stripLeading();
        int separator = line.indexOf('=');
        if (separator <= 0) continue;
        String key = line.substring(0, separator).strip();
        String value = line.substring(separator + 1).strip();
        if (value.length() >= 2
            && ((value.startsWith("\"") && value.endsWith("\""))
                || (value.startsWith("'") && value.endsWith("'")))) {
          value = value.substring(1, value.length() - 1);
        }
        values.put(key, value);
      }
      return values;
    } catch (IOException e) {
      throw new SQLException("Could not read local database configuration.", e);
    }
  }
}
