package crypticlib.database;

import crypticlib.database.annotation.Field;
import crypticlib.database.annotation.Index;
import crypticlib.database.annotation.Table;
import crypticlib.database.connection.ConnectionSource;
import crypticlib.database.dao.Dao;
import crypticlib.database.dao.DaoManager;
import crypticlib.database.table.TableUtils;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 组合索引声明与建索引流程的用例
 */
class TableIndexTest {

    /**
     * 唯一索引的列用字段名声明，普通索引用列名声明，覆盖两种写法
     */
    @Table(name = "index_test", indexes = {
        @Index(name = "uq_index_test_owner_recipe", columns = {"owner_uuid", "recipeKey"}, unique = true),
        @Index(columns = {"recipe_key"})
    })
    static class IndexedEntry {

        @Field(id = true, generated = true)
        private long id;

        @Field(name = "owner_uuid", nullable = false)
        private UUID ownerUuid;

        @Field(name = "recipe_key", nullable = false)
        private String recipeKey;

        IndexedEntry() {
        }

        IndexedEntry(UUID ownerUuid, String recipeKey) {
            this.ownerUuid = ownerUuid;
            this.recipeKey = recipeKey;
        }

    }

    @Test
    void createsDeclaredIndexesAndStaysIdempotent() throws Exception {
        TestDatabases.assumeAvailable();
        try (ConnectionSource source = TestDatabases.source("table_index")) {
            TableUtils.dropTable(source, IndexedEntry.class);
            TableUtils.createTableIfNotExists(source, IndexedEntry.class);
            //表已存在时再建一次: 索引判断应走"已存在"分支而不是抛错
            TableUtils.createTableIfNotExists(source, IndexedEntry.class);

            Set<String> indexes = indexNames(source, "index_test");
            assertTrue(indexes.contains("UQ_INDEX_TEST_OWNER_RECIPE"), "missing unique index: " + indexes);
            assertTrue(indexes.contains("IDX_INDEX_TEST_RECIPE_KEY"), "missing default-named index: " + indexes);
        }
    }

    @Test
    void uniqueIndexRejectsDuplicateRows() throws Exception {
        TestDatabases.assumeAvailable();
        try (ConnectionSource source = TestDatabases.source("table_index_unique")) {
            TestDatabases.resetTable(source, IndexedEntry.class);
            Dao<IndexedEntry> dao = DaoManager.createDao(source, IndexedEntry.class);
            UUID owner = UUID.randomUUID();

            dao.create(new IndexedEntry(owner, "minecraft:stick"));
            //同一玩家 + 同一配方第二次写入必须被唯一索引拦下
            assertThrows(SQLException.class, () -> dao.create(new IndexedEntry(owner, "minecraft:stick")));
            //换配方键则允许
            assertEquals(1, dao.create(new IndexedEntry(owner, "minecraft:planks")));
        }
    }

    private static Set<String> indexNames(ConnectionSource source, String tableName) throws SQLException {
        Set<String> names = new HashSet<>();
        Connection connection = source.getConnection();
        try {
            DatabaseMetaData metaData = connection.getMetaData();
            for (String candidate : new String[]{tableName, tableName.toUpperCase(Locale.ROOT)}) {
                try (ResultSet resultSet = metaData.getIndexInfo(connection.getCatalog(), null, candidate, false, true)) {
                    while (resultSet.next()) {
                        String name = resultSet.getString("INDEX_NAME");
                        if (name != null) {
                            names.add(name.toUpperCase(Locale.ROOT));
                        }
                    }
                }
            }
        } finally {
            source.releaseConnection(connection);
        }
        return names;
    }

}
