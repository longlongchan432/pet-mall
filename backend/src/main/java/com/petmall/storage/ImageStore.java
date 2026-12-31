package com.petmall.storage;

import java.io.IOException;

/**
 * 图片落盘。实现方决定落到本机还是远端文件服务器，调用方只认返回的对外 URL。
 *
 * <p>对象前缀决定图片的「寿命」（docs/ai/ai-vision-v1.md §3.2）：
 * <ul>
 *   <li>{@link #PREFIX_PRODUCT} —— 商品图，永久保留，与历史数据同名结构，老图按同名 key 迁移；</li>
 *   <li>{@link #PREFIX_CHAT} —— 会话图，OSS 生命周期 30 天自动删除（不替用户永久存照片）。</li>
 * </ul>
 */
public interface ImageStore {

    /** 商品图前缀：永久保留。 */
    String PREFIX_PRODUCT = "upload/";

    /** 会话图前缀：给 OSS 生命周期规则挂 30 天过期。 */
    String PREFIX_CHAT = "chat/";

    /** 默认按商品图存（历史行为）。 */
    String save(byte[] data, String extension) throws IOException;

    /** 指定对象前缀，见 {@link #PREFIX_PRODUCT} / {@link #PREFIX_CHAT}。 */
    String save(byte[] data, String extension, String prefix) throws IOException;
}
