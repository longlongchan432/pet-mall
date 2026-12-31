package com.petmall.entity;

import lombok.Data;

import java.util.Date;

/**
 * 系统公告（docs/trade/in-site-notification-v1.md §9）。
 *
 * <p>不给每个用户复制一条记录：一条公告 × 1000 用户 = 1000 行纯浪费，
 * 改成 announcement + announcement_read（只记"谁读过"）。
 */
@Data
public class Announcement {
    private Long id;
    private String title;
    private String content;
    /** NULL=所有人；0 买家；1 商家；2 管理员 */
    private Integer targetRole;
    private Date publishTime;
    private Date expireTime;
    /** 1 发布 / 0 下线 */
    private Integer status;
    private Date createTime;
    /** 非表字段：当前用户的已读时间（左连 announcement_read） */
    private Date readAt;
}
