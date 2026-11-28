package crypticlib.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 {@link ConfigWrapper#update} 的语义：整段读改写持锁、成功后保存、失败时丢弃半成品。
 */
public class ConfigWrapperUpdateTest {

    /**
     * 最小可测子类：配置内容就是一份列表。
     * reloadConfig 从"已落盘"的内容重建配置，saveConfig 把当前内容写回"已落盘"，
     * 用来观察一次修改究竟是被保存了、还是被丢弃了。
     */
    private static class ListConfigWrapper extends ConfigWrapper<List<String>> {

        private List<String> persisted = new ArrayList<>();
        private int saves;

        ListConfigWrapper(File file) {
            super(file);
        }

        @Override
        public void reloadConfig() {
            synchronized (lock) {
                //父类构造器里会先回调本方法, 那时 persisted 字段还没初始化
                config = persisted == null ? new ArrayList<>() : new ArrayList<>(persisted);
            }
        }

        @Override
        public void saveConfig() {
            synchronized (lock) {
                persisted = new ArrayList<>(config);
                saves++;
            }
        }

        @Override
        public boolean contains(String key) {
            return false;
        }

        @Override
        public void set(@NotNull String key, @Nullable Object object) {
        }

        @Override
        public void setComments(@NotNull String key, @Nullable List<String> comments) {
        }

        @Override
        public @Nullable List<String> getComments(@NotNull String key) {
            return null;
        }

        Object lock() {
            return lock;
        }
    }

    @Test
    @DisplayName("update 在持锁状态下执行修改，并在修改完成后保存")
    void updateMutatesUnderLockAndSaves(@TempDir Path dir) {
        ListConfigWrapper wrapper = new ListConfigWrapper(dir.resolve("config.yml").toFile());
        AtomicBoolean holdsLock = new AtomicBoolean();

        wrapper.update(config -> {
            holdsLock.set(Thread.holdsLock(wrapper.lock()));
            config.add("entry");
        });

        assertTrue(holdsLock.get(), "修改过程应处于持锁状态，否则并发修改仍会互相覆盖");
        assertEquals(List.of("entry"), wrapper.persisted, "修改应已保存");
        assertEquals(1, wrapper.saves, "一次 update 只保存一次");
    }

    @Test
    @DisplayName("修改中途抛异常时不保存，并丢弃内存里的半成品")
    void failedUpdateDiscardsPartialChanges(@TempDir Path dir) {
        ListConfigWrapper wrapper = new ListConfigWrapper(dir.resolve("config.yml").toFile());
        wrapper.update(config -> config.add("kept"));

        assertThrows(IllegalStateException.class, () -> wrapper.update(config -> {
            config.add("half-written");
            throw new IllegalStateException("boom");
        }));

        assertEquals(List.of("kept"), wrapper.persisted, "异常时不应保存");
        assertEquals(List.of("kept"), wrapper.config(), "内存里的半成品应被丢弃");
        assertEquals(1, wrapper.saves, "只有成功的那次保存生效");
    }

    @Test
    @DisplayName("并发 update 不会丢失彼此的修改")
    void concurrentUpdatesDoNotLoseEachOther(@TempDir Path dir) throws InterruptedException {
        ListConfigWrapper wrapper = new ListConfigWrapper(dir.resolve("config.yml").toFile());
        int threads = 8;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        try {
            for (int i = 0; i < threads; i++) {
                int index = i;
                pool.submit(() -> {
                    try {
                        start.await();
                        wrapper.update(config -> config.add("entry-" + index));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertTrue(done.await(10, TimeUnit.SECONDS), "并发修改应在超时前完成");
        } finally {
            pool.shutdownNow();
        }

        assertEquals(threads, wrapper.config().size(), "每次修改都应保留");
        assertEquals(threads, wrapper.persisted.size(), "落盘内容应包含全部修改");
        assertEquals(threads, wrapper.saves, "每次 update 各保存一次");
    }
}
