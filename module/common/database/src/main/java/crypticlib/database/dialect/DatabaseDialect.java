package crypticlib.database.dialect;

import crypticlib.database.table.ColumnInfo;
import crypticlib.database.table.IndexInfo;
import crypticlib.database.table.TableInfo;

import java.util.List;

/**
 * 数据库方言接口，用于适配不同数据库的 SQL 语法差异
 */
public interface DatabaseDialect {

    /**
     * 引用标识符（表名、列名）
     */
    String quoteIdentifier(String identifier);

    /**
     * 获取自增列定义 SQL
     */
    String getAutoIncrementSql();

    /**
     * 追加分页语句
     *
     * @param sql    原始 SQL
     * @param limit  取多少行，负数表示未设置限制（此时原样返回 sql），0 表示取 0 行
     * @param offset 跳过多少行，0 表示不跳过
     */
    String appendLimitOffset(String sql, long limit, long offset);

    /**
     * 获取布尔类型的 SQL 定义
     */
    String getBooleanType();

    /**
     * 映射列对应的 SQL 类型
     * <p>
     * 入参携带完整列上下文（Java 类型、显式声明的列类型与长度、字段名等），
     * 不需要长度的类型可以用默认映射，String/枚举可以结合声明的长度决定长度。
     * 无法识别的 Java 类型必须抛出异常，不能静默降级为字符串列。
     */
    String mapJavaType(ColumnInfo columnInfo);

    /**
     * 生成建表 SQL
     */
    String generateCreateTableSql(TableInfo tableInfo);

    /**
     * 生成建索引 SQL
     * <p>
     * 语句不带 IF NOT EXISTS：各方言对该子句的支持不一致（MySQL 8 不支持），
     * 是否已存在由 {@code TableUtils} 通过数据库元数据判断
     */
    String generateCreateIndexSql(TableInfo tableInfo, IndexInfo indexInfo);

    /**
     * 生成插入 SQL
     */
    String generateInsertSql(TableInfo tableInfo);

    /**
     * 生成更新 SQL
     */
    String generateUpdateSql(TableInfo tableInfo);

    /**
     * 生成删除 SQL
     */
    String generateDeleteSql(TableInfo tableInfo);

    /**
     * 生成根据 ID 查询 SQL
     */
    String generateQueryByIdSql(TableInfo tableInfo);

    /**
     * 生成查询全部 SQL
     */
    String generateQueryAllSql(TableInfo tableInfo);

    /**
     * 生成替换（INSERT OR REPLACE）SQL
     */
    String generateReplaceSql(TableInfo tableInfo);

    /**
     * 获取列定义 SQL 片段
     */
    String generateColumnDefinition(ColumnInfo columnInfo);

    /**
     * 转换查询参数类型
     * 将 Java 对象转换为 JDBC 兼容的类型
     *
     * @param value 原始参数值
     * @return 转换后的参数值
     */
    Object preprocessParameter(Object value);

}
