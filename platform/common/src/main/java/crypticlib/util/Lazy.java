package crypticlib.util;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 懒加载缓存,未初始化时通过创建代码初始化并缓存对象
 *
 * @param <T> 缓存的对象类型
 */
public interface Lazy<T> {

    /**
     * 获取缓存的对象,未初始化时通过创建代码初始化
     */
    T get();

    /**
     * 使对象失效,下次获取时通过创建代码重新创建
     */
    void invalidate();

    /**
     * 通过创建代码创建懒加载缓存
     */
    static <T> Lazy<T> of(@NotNull Supplier<T> supplier) {
        Objects.requireNonNull(supplier);
        return new SimpleLazy<>(supplier);
    }

    class SimpleLazy<T> implements Lazy<T> {

        private final Supplier<T> supplier;
        private volatile boolean initialized;
        private volatile T value;

        public SimpleLazy(Supplier<T> supplier) {
            this.supplier = supplier;
        }


        @Override
        public T get() {
            //先读值再判标记: 只判标记会与 invalidate() 交错 —— 标记仍为 true 而值已被清空, 从而返回 null
            T local = value;
            if (local != null) {
                return local;
            }
            synchronized (this) {
                if (!initialized) {
                    value = supplier.get();
                    initialized = true;
                }
                return value;
            }
        }

        @Override
        public void invalidate() {
            synchronized (this) {
                initialized = false;
                value = null;
            }
        }

    }

}
