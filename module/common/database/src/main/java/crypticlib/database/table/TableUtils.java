package crypticlib.database.table;

import crypticlib.database.annotation.Table;
import crypticlib.database.connection.ConnectionSource;
import crypticlib.database.dialect.DatabaseDialect;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

/**
 * 表操作工具类
 */
public class TableUtils {

    /**
     * 创建表（如果不存在），并补齐 {@link Table#indexes()} 声明的索引
     * <p>
     * 表已存在时建表语句不生效，但索引仍需单独判断后创建，因此索引不受「表是否新建」影响。
     */
    public static void createTableIfNotExists(ConnectionSource source, Class<?> entityClass) throws SQLException {
        TableInfo tableInfo = TableInfo.of(entityClass);
        DatabaseDialect dialect = source.getDialect();
        String sql = dialect.generateCreateTableSql(tableInfo);

        Connection connection = source.getConnection();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.executeUpdate();
        } finally {
            source.releaseConnection(connection);
        }
        createIndexesIfNotExists(source, tableInfo);
    }

    /**
     * 创建表，并补齐 {@link Table#indexes()} 声明的索引
     */
    public static void createTable(ConnectionSource source, Class<?> entityClass) throws SQLException {
        TableInfo tableInfo = TableInfo.of(entityClass);
        DatabaseDialect dialect = source.getDialect();
        String sql = dialect.generateCreateTableSql(tableInfo);

        // 移除 IF NOT EXISTS
        sql = sql.replace("IF NOT EXISTS ", "");

        Connection connection = source.getConnection();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.executeUpdate();
        } finally {
            source.releaseConnection(connection);
        }
        createIndexesIfNotExists(source, tableInfo);
    }

    /**
     * 为实体声明了 {@link Table#indexes()} 的表补齐索引
     * <p>
     * 创建前用数据库元数据判断索引是否已存在，避免重复创建报错（MySQL 不支持
     * {@code CREATE INDEX IF NOT EXISTS}）。表中已有违反唯一约束的重复数据时，
     * 唯一索引会创建失败并抛出 {@link SQLException}，需要调用方先自行清理。
     */
    public static void createIndexesIfNotExists(ConnectionSource source, Class<?> entityClass) throws SQLException {
        createIndexesIfNotExists(source, TableInfo.of(entityClass));
    }

    private static void createIndexesIfNotExists(ConnectionSource source, TableInfo tableInfo) throws SQLException {
        if (tableInfo.getIndexes().isEmpty()) {
            return;
        }
        DatabaseDialect dialect = source.getDialect();
        Connection connection = source.getConnection();
        try {
            for (IndexInfo indexInfo : tableInfo.getIndexes()) {
                if (indexExists(connection, tableInfo.getTableName(), indexInfo.getName())) {
                    continue;
                }
                try (PreparedStatement stmt = connection.prepareStatement(
                    dialect.generateCreateIndexSql(tableInfo, indexInfo))) {
                    stmt.executeUpdate();
                } catch (SQLException e) {
                    //元数据判断可能因驱动对表名大小写的处理而漏判, 已存在时按幂等处理
                    if (!isIndexAlreadyExists(e)) {
                        throw e;
                    }
                }
            }
        } finally {
            source.releaseConnection(connection);
        }
    }

    /**
     * 判断索引是否已存在
     * <p>
     * 不同驱动对表名大小写的处理不一致（如 H2 把未加引号的标识符转大写），
     * 索引名比较忽略大小写，表名则按原值、全大写、全小写各查一遍
     */
    private static boolean indexExists(Connection connection, String tableName, String indexName) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        String[] tableNames = {tableName, tableName.toUpperCase(Locale.ROOT), tableName.toLowerCase(Locale.ROOT)};
        for (String candidate : tableNames) {
            try (ResultSet resultSet = metaData.getIndexInfo(connection.getCatalog(), null, candidate, false, true)) {
                while (resultSet.next()) {
                    String name = resultSet.getString("INDEX_NAME");
                    if (name != null && name.equalsIgnoreCase(indexName)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 索引已存在
     * <p>
     * MySQL 的重复索引是错误码 1061，其余数据库把原因写在消息里；两者都不匹配时说明是真正的失败
     * （例如唯一索引建在已有重复数据上），必须原样抛出
     */
    private static boolean isIndexAlreadyExists(SQLException e) {
        if (e.getErrorCode() == 1061) {
            return true;
        }
        String message = e.getMessage();
        return message != null && message.toLowerCase(Locale.ROOT).contains("already exists");
    }

    /**
     * 删除表
     */
    public static void dropTable(ConnectionSource source, Class<?> entityClass) throws SQLException {
        TableInfo tableInfo = TableInfo.of(entityClass);
        DatabaseDialect dialect = source.getDialect();
        String sql = "DROP TABLE IF EXISTS " + dialect.quoteIdentifier(tableInfo.getTableName());

        Connection connection = source.getConnection();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.executeUpdate();
        } finally {
            source.releaseConnection(connection);
        }
    }

    /**
     * 清空表
     */
    public static void clearTable(ConnectionSource source, Class<?> entityClass) throws SQLException {
        TableInfo tableInfo = TableInfo.of(entityClass);
        String sql = "DELETE FROM " + source.getDialect().quoteIdentifier(tableInfo.getTableName());

        Connection connection = source.getConnection();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.executeUpdate();
        } finally {
            source.releaseConnection(connection);
        }
    }

}
