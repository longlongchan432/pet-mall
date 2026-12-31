package com.petmall.task;

/**
 * 查单补偿退避链的间隔（docs/TODO.md 第 7 项）：支付单/充值单创建后
 * 30s/1m/2m/5m/10m 各向渠道主动查一次，链跑完仍未支付就交给降频扫表兜底。
 */
public final class ReconcileBackoff {
    /** 下标即 step：第 step 条消息的延时秒数 */
    public static final long[] SECONDS = {30, 60, 120, 300, 600};

    /** 退避链总条数 */
    public static int length() {
        return SECONDS.length;
    }

    private ReconcileBackoff() {
    }
}
