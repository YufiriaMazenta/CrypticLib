package crypticlib.database.annotation;

import java.lang.annotation.*;

/**
 * 标记一个类为数据库表实体
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Table {

    /**
     * 表名，默认使用小写的类名
     */
    String name() default "";

    /**
     * 组合索引声明
     * <p>
     * 单列唯一用 {@link Field#unique()} 即可；多列唯一（如「玩家 + 配方」联合去重）只能用这里声明。
     * 建表时会一并创建，表已存在时按索引名判断后补齐。
     */
    Index[] indexes() default {};

}
