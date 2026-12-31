package com.petmall.mq;

import com.alibaba.fastjson.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import javax.annotation.PostConstruct;

/**
 * 调 AI 服务的增量索引接口（docs/ai/rag-event-index-v1.md §5.1）。
 *
 * <p>只传 productId，商品文本由 AI 侧回源拉取——避免「消息里的旧描述覆盖新索引」。
 * AI 侧非 2xx 一律抛异常，让 RocketMQ 按自带策略重试（16 次退避，仍失败进 DLQ）。
 */
@Component
public class RagIndexClient {
    private static final Logger log = LoggerFactory.getLogger(RagIndexClient.class);

    @Autowired private RagEventProperties props;

    private RestTemplate restTemplate;

    @PostConstruct
    void init() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.getHttpTimeoutMs());
        factory.setReadTimeout(props.getHttpTimeoutMs());
        restTemplate = new RestTemplate(factory);
    }

    public void index(Long productId) {
        if (!props.isEnabled()) {
            return;
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String token = props.getAiIndexToken();
        if (token != null && !token.trim().isEmpty()) {
            headers.set("X-Rag-Index-Token", token.trim());
        }
        JSONObject body = new JSONObject();
        body.put("productId", productId);

        ResponseEntity<String> resp = restTemplate.postForEntity(
                props.getAiIndexUrl(), new HttpEntity<>(body.toJSONString(), headers), String.class);
        if (!resp.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("AI 增量索引返回 " + resp.getStatusCode());
        }
        log.info("RAG 增量索引完成 productId={} 返回={}", productId, resp.getBody());
    }
}
