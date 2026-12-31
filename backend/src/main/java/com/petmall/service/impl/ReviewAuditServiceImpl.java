package com.petmall.service.impl;

import com.petmall.entity.Review;
import com.petmall.service.ReviewAuditService;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 评价自动审核规则引擎（docs/trade/review-auto-audit-v1.md）。
 *
 * <p>默认放行，只有确定性违规才 REJECT、模糊可疑才 MANUAL。
 * 词库从 classpath 读取，启动时加载一次。</p>
 */
@Service
public class ReviewAuditServiceImpl implements ReviewAuditService {
    private static final Logger log = LoggerFactory.getLogger(ReviewAuditServiceImpl.class);

    private static final Pattern PURE_SYMBOL = Pattern.compile("[\\d\\p{Punct}\\s，。！？、；：]+");
    private static final Pattern REPEAT_CHAR = Pattern.compile("^(.)\\1{3,}$");
    private static final String RECENT_KEY = "petmall:review:recent:";

    private final Set<String> sensitive = new HashSet<>();
    private final List<String> negative = new ArrayList<>();
    private final List<String> positive = new ArrayList<>();

    @Autowired private RedissonClient redisson;

    @Value("${review.audit.min-length:5}")
    private int minLength;
    @Value("${review.audit.recent-window-minutes:10}")
    private int recentWindowMinutes;
    @Value("${review.audit.recent-threshold:3}")
    private int recentThreshold;

    public ReviewAuditServiceImpl() {
        loadWords();
    }

    private void loadWords() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("review-sensitive-words.txt").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (line.startsWith("[NEG]")) negative.add(line.substring(5));
                else if (line.startsWith("[POS]")) positive.add(line.substring(5));
                else sensitive.add(line);
            }
            log.info("评价审核词库加载完成：敏感词 {} / 负面词 {} / 正面词 {}",
                    sensitive.size(), negative.size(), positive.size());
        } catch (Exception e) {
            log.warn("评价审核词库加载失败，敏感词过滤不可用: {}", e.getMessage());
        }
    }

    @Override
    public Result audit(Review review, Long userId) {
        String content = review.getContent() == null ? "" : review.getContent().trim();

        // ── R1~R4：确定性违规 → 直接拒绝 ────────────────────────
        if (content.length() < minLength) return Result.reject("评价内容太短（至少 " + minLength + " 字）");
        if (PURE_SYMBOL.matcher(content).matches()) return Result.reject("评价内容无有效文字");
        if (REPEAT_CHAR.matcher(content).matches()) return Result.reject("评价内容重复字符过多");
        for (String word : sensitive) {
            if (content.contains(word)) return Result.reject("评价包含违规内容");
        }

        // ── R5：评分与情感矛盾 → 转人工 ─────────────────────────
        Integer rating = review.getRating();
        if (rating != null) {
            if (rating >= 5 && containsAny(content, negative)) return Result.manual("五星评价包含负面内容，需人工确认");
            if (rating <= 1 && containsAny(content, positive)) return Result.manual("一星评价包含正面内容，需人工确认");
        }

        // ── R6：短时高频 → 第 3 条起转人工 ──────────────────────
        try {
            RAtomicLong counter = redisson.getAtomicLong(RECENT_KEY + userId);
            long n = counter.incrementAndGet();
            counter.expire(recentWindowMinutes, TimeUnit.MINUTES);
            if (n >= recentThreshold) {
                return Result.manual("短时间内提交多条评价，需人工确认");
            }
        } catch (Exception e) {
            log.warn("评价高频计数不可用（Redis 故障，放行）: {}", e.getMessage());
        }

        return Result.pass();
    }

    private boolean containsAny(String content, List<String> words) {
        for (String word : words) if (content.contains(word)) return true;
        return false;
    }
}
