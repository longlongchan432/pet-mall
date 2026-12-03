package com.petmall.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CpolarNotifyUpdaterTest {

    @Test
    void parsesUrlFromRealCpolarLog() throws Exception {
        // 样本来自虚拟机上真实的 /var/log/cpolar/access.log（NewTunnel 消息）
        Path tmp = Files.createTempFile("cpolar-log", ".log");
        try (InputStream in = getClass().getResourceAsStream("/cpolar-newtunnel-sample.log")) {
            assertNotNull(in, "测试资源缺失");
            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        CpolarNotifyUpdater updater = new CpolarNotifyUpdater();
        ReflectionTestUtils.setField(updater, "logPath", tmp.toString());
        assertEquals("https://3f06cfc4.r43.cpolar.top", updater.readCurrentUrl());
        Files.deleteIfExists(tmp);
    }

    @Test
    void returnsNullWhenLogMissing() {
        CpolarNotifyUpdater updater = new CpolarNotifyUpdater();
        ReflectionTestUtils.setField(updater, "logPath",
                System.getProperty("java.io.tmpdir") + "/no-such-cpolar-log-" + System.nanoTime());
        assertNull(updater.readCurrentUrl());
    }
}
