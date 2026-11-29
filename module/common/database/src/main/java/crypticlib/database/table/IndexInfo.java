package crypticlib.database.table;

import java.util.List;

/**
 * 索引元数据
 * <p>
 * 列名在解析阶段已统一转换为数据库列名，方言生成 SQL 时直接引用即可。
 */
public class IndexInfo {

    private final String name;
    private final List<String> columns;
    private final boolean unique;

    public IndexInfo(String name, List<String> columns, boolean unique) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Index name must not be empty");
        }
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("Index \"" + name + "\" must declare at least one column");
        }
        this.name = name;
        this.columns = List.copyOf(columns);
        this.unique = unique;
    }

    public String getName() {
        return name;
    }

    public List<String> getColumns() {
        return columns;
    }

    public boolean isUnique() {
        return unique;
    }

}
