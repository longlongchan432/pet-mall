package com.petmall.service;

import com.petmall.entity.Review;

/** 评价自动审核（docs/trade/review-auto-audit-v1.md）。 */
public interface ReviewAuditService {

    enum Decision { PASS, MANUAL, REJECT }

    class Result {
        private final Decision decision;
        private final String reason;
        public Result(Decision decision, String reason) {
            this.decision = decision;
            this.reason = reason;
        }
        public Decision getDecision() { return decision; }
        public String getReason() { return reason; }
        public static Result pass() { return new Result(Decision.PASS, null); }
        public static Result manual(String reason) { return new Result(Decision.MANUAL, reason); }
        public static Result reject(String reason) { return new Result(Decision.REJECT, reason); }
    }

    /** 对提交的评价做规则审核。 */
    Result audit(Review review, Long userId);
}
