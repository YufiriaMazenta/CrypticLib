package crypticlib.database.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 组合索引声明，配合 {@link Table#indexes()} 使用
 * <p>
 * 单列唯一用 {@link Field#unique()} 即可；多列唯一无法用列级约束表达，必须通过本注解声明组合索引。
 * <p>
 * 列名既可以写数据库列名（{@link Field#name()}），也可以写字段名，解析时会统一转换成列名。
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface Index {

    /**
     * 索引名，留空时按「uq_/idx_ + 表名 + 列名」自动生成
     * <p>
     * 名字只在同一个表内需要唯一。数据库对索引名长度有限制（如 MySQL 为 64），自动生成的名字超出时会截断
     */
    String name() default "";

    /**
     * 参与索引的列，按声明顺序拼接
     */
    String[] columns();

    /**
     * 是否唯一索引
     */
    boolean unique() default false;

}
