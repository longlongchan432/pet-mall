package com.petmall.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 客户端：显式配置快速失败参数。
 *
 * <p>为什么要自己配：Spring Boot 的 spring.redis.timeout 管不到 Redisson 的连接重试，
 * 默认 retryAttempts=3 + retryInterval=1500ms 会让 Redis 宕机时接口卡 10 秒以上。
 * 这里降到 1 次重试 / 500ms 间隔 / 2s 超时，配合 AuthService 的降级和
 * SeckillController 的 503，让故障在 2~3 秒内明确返回，而不是卡到前端超时。
 *
 * <p>用 @Bean 而不是 redisson.yaml：YAML 不经过 Spring 占位符解析，
 * 而容器（petmall-redis）和本机（127.0.0.1:6390）的地址不同，必须走 @Value 环境变量。
 */
@Configuration
public class RedissonConfig {

    @Value("${REDIS_HOST:petmall-redis}")
    private String host;

    @Value("${REDIS_PORT:6379}")
    private int port;

    @Value("${REDIS_PASSWORD:123456}")
    private String password;

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        Config config = new Config();
        String address = "redis://" + host + ":" + port;
        config.useSingleServer()
                .setAddress(address)
                .setPassword(password)
                .setDatabase(0)
                .setTimeout(2000)            // 单次命令超时 2 秒
                .setRetryAttempts(1)         // 默认 3 次 → 1 次，避免故障时长等待
                .setRetryInterval(500)       // 重试间隔 500ms（默认 1500ms）
                .setConnectionPoolSize(32)
                .setConnectionMinimumIdleSize(8);
        config.setThreads(8);
        config.setNettyThreads(16);
        return Redisson.create(config);
    }
}
