package crypticlib.config;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证解析失败时的文件处置：原文件移走为 .broken，且不会静默降级为默认配置。
 */
public class ConfigWrapperBrokenFileTest {

    /** 内容含该标记即视为解析失败，模拟真实的"由解析器决定成败" */
    private static final String BAD_MARKER = "[bad";

    /**
     * 最小可测子类：reloadConfig 复刻三个平台实现的结构 ——
     * 解析失败时调 backupBrokenConfigFile() 后抛异常，绝不以空配置继续。
     */
    private static class TestConfigWrapper extends ConfigWrapper<Object> {

        /** saveDefaultConfigFile 实际创建出配置文件的次数 */
        int defaultsWritten;

        TestConfigWrapper(File file) {
            super(file);
        }

        @Override
        public void reloadConfig() {
            synchronized (lock) {
                saveDefaultConfigFile();
                if (parseFails()) {
                    backupBrokenConfigFile();
                    throw new IllegalStateException(
                        "Failed to parse config file " + configFile
                            + ", the original file has been moved to " + brokenConfigFile().getName());
                }
                config = new Object();
            }
        }

        private boolean parseFails() {
            if (!configFile.exists()) {
                return false;
            }
            try {
                return new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8)
                    .contains(BAD_MARKER);
            } catch (IOException e) {
                return false;
            }
        }

        @Override
        public void saveDefaultConfigFile() {
            boolean existedBefore = configFile.exists();
            super.saveDefaultConfigFile();
            if (!existedBefore && configFile.exists()) {
                defaultsWritten++;
            }
        }

        @Override public boolean contains(String key) { return false; }
        @Override public void set(@NotNull String key, @Nullable Object object) { }
        @Override public void setComments(@NotNull String key, @Nullable List<String> comments) { }
        @Override public @Nullable List<String> getComments(@NotNull String key) { return null; }
        @Override public void saveConfig() { }
    }

    @Test
    @DisplayName("解析失败时原文件被移走，不留在原位")
    void brokenFileIsMovedNotCopied(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "broken: [bad");

        assertThrows(IllegalStateException.class, () -> new TestConfigWrapper(config));

        assertFalse(config.exists(), "源文件应已被移走，而非复制后留在原位");
        File broken = brokenOf(config);
        assertTrue(broken.exists(), "应生成 .broken 文件");
        assertEquals("broken: [bad", read(broken), ".broken 应保留原始内容");
    }

    @Test
    @DisplayName("存在 .broken 时拒绝释放默认配置，不静默降级")
    void refusesToWriteDefaultsWhenBrokenExists(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "broken: [bad");

        // 第一次：解析失败，原文件移走
        assertThrows(IllegalStateException.class, () -> new TestConfigWrapper(config));
        assertFalse(config.exists());

        // 第二次：源文件已不存在且 .broken 仍在。
        // 若此时静默释放默认配置，插件会带着默认值正常启动，管理员的自定义值就悄悄丢了
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> new TestConfigWrapper(config));
        assertTrue(e.getMessage().contains(".broken"), "错误信息应指向 .broken: " + e.getMessage());
        assertFalse(config.exists(), "拒绝时不应创建出配置文件");
        assertTrue(brokenOf(config).exists(), ".broken 应保持原样，等管理员处理");
    }

    @Test
    @DisplayName("移除 .broken 后可正常释放默认配置")
    void defaultsWrittenAfterBrokenRemoved(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "broken: [bad");
        assertThrows(IllegalStateException.class, () -> new TestConfigWrapper(config));

        assertTrue(brokenOf(config).delete(), "测试前置：删除 .broken");

        TestConfigWrapper wrapper = new TestConfigWrapper(config);
        assertTrue(config.exists(), "清理 .broken 后应能重新创建配置文件");
        assertEquals(1, wrapper.defaultsWritten);
        assertNotNull(wrapper.config());
    }

    @Test
    @DisplayName("已存在的 .broken 会被覆盖，只保留最近一次坏文件")
    void brokenFileIsOverwritten(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "first: [bad");
        assertThrows(IllegalStateException.class, () -> new TestConfigWrapper(config));
        assertEquals("first: [bad", read(brokenOf(config)));

        // 管理员放回一份仍然有问题的配置，再次加载
        writeConfig(dir, "second: [bad");
        assertThrows(IllegalStateException.class, () -> new TestConfigWrapper(config));

        assertEquals("second: [bad", read(brokenOf(config)), ".broken 应被最新的坏文件覆盖");
        assertFalse(config.exists());
    }

    @Test
    @DisplayName("解析成功时不产生 .broken，也不改动原文件")
    void successLeavesFilesUntouched(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "ok: true");

        TestConfigWrapper wrapper = new TestConfigWrapper(config);
        assertNotNull(wrapper.config());

        assertTrue(config.exists(), "解析成功不应移走源文件");
        assertEquals("ok: true", read(config), "解析成功不应改写内容");
        assertFalse(brokenOf(config).exists());
        assertEquals(0, wrapper.defaultsWritten, "文件已存在时不应释放默认配置");
    }

    @Test
    @DisplayName("brokenConfigFile 与配置文件同目录同名加 .broken 后缀")
    void brokenPathDerivation(@TempDir Path dir) throws IOException {
        File config = writeConfig(dir, "ok: true");
        TestConfigWrapper wrapper = new TestConfigWrapper(config);

        File broken = wrapper.brokenConfigFile();
        assertEquals(config.getParentFile(), broken.getParentFile());
        assertEquals(config.getName() + ".broken", broken.getName());
    }

    // ==================== 辅助方法 ====================

    private static File writeConfig(Path dir, String content) throws IOException {
        File config = dir.resolve("config.yml").toFile();
        Files.write(config.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return config;
    }

    private static File brokenOf(File config) {
        return new File(config.getAbsolutePath() + ".broken");
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
