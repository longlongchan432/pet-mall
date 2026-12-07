package com.petmall.service;

import com.petmall.dto.SeckillUpdateRequest;
import java.util.Map;

/** 秒杀服务：Redis 原子抢占 + 库存预扣 + Redis Stream 异步落库。 */
public interface SeckillService {

    /** 管理员初始化活动：把 DB 活动库存写进 Redis，幂等。 */
    boolean initActivity(Long activityId);

    /** 用户抢购：返回 QUEUED / FAILED 的结果快照（P2 起不再同步建单）。 */
    Map<String, Object> buy(Long activityId, Long userId);

    /** 前端轮询本次抢购结果。 */
    Map<String, Object> result(String messageId);

    /**
     * 消费 Stream 中的待落库消息（定时任务调用）。
     *
     * @return 本轮成功落库的消息数
     */
    int consumePendingOrders();

    /** §15 编辑活动：校验字段约束 + DB 更新 + Redis 缓存同步（失败回滚 DB）。 */
    boolean updateActivity(Long activityId, SeckillUpdateRequest req);

    /** §15 取消活动：status=2 + 删 Redis 名额，已产生订单不回滚。 */
    boolean cancelActivity(Long activityId);
}
