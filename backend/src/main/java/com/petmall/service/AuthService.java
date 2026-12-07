package com.petmall.service;

/** 认证相关的 Redis 操作：登录爆破防护 + token 版本号。 */
public interface AuthService {
    /** 是否被爆破锁定。 */
    boolean isLocked(String ip, String username);

    /** 登录失败一次；返回是否触发锁定（达到阈值）。 */
    boolean recordFailure(String ip, String username);

    /** 登录成功：清空该维度的失败计数与锁定标记。 */
    void clearFailures(String ip, String username);

    /**
     * 读取当前 token 版本号；Redis 不可用时返回 -1（哨兵值，表示"读不到"）。
     * 拦截器见到 -1 会跳过校验——不能拿假值 1 去比对，否则高版本号用户会被误踢。
     */
    long getVersion(Long userId);

    /** 版本号 +1，让该用户所有旧 token 立即失效。 */
    void bumpVersion(Long userId);
}
