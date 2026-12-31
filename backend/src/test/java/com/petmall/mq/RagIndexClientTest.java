package com.petmall.mq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 调 AI 增量索引接口的契约（docs/ai/rag-event-index-v1.md §5.1）。
 *
 * <p>重点：AI 侧返回非 2xx 必须**抛异常**，这样 RocketMQ 消费者才会返回 RECONSUME_LATER 触发重试；
 * 如果在这里把异常吞掉，事件就静默丢了。
 */
class RagIndexClientTest {

    private static final String URL = "http://127.0.0.1:8082/api/rag/index";

    private RagEventProperties props;
    private RagIndexClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        props = new RagEventProperties();
        props.setAiIndexUrl(URL);
        client = new RagIndexClient();
        ReflectionTestUtils.setField(client, "props", props);
        client.init();
        RestTemplate restTemplate = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        server = MockRestServiceServer.bindTo(restTemplate).build();
    }

    @Test
    void 正常返回时带productId且成功() {
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.productId").value(123))
                .andRespond(withSuccess("{\"code\":200,\"data\":{\"chunks\":6}}", MediaType.APPLICATION_JSON));

        client.index(123L);

        server.verify();
    }

    @Test
    void 配置了token时带上请求头() {
        props.setAiIndexToken("s3cret");
        server.expect(requestTo(URL))
                .andExpect(header("X-Rag-Index-Token", "s3cret"))
                .andRespond(withSuccess("{\"code\":200}", MediaType.APPLICATION_JSON));

        client.index(1L);

        server.verify();
    }

    @Test
    void AI返回503时抛异常以触发MQ重试() {
        server.expect(requestTo(URL))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":503}"));

        RestClientResponseException ex = assertThrows(RestClientResponseException.class, () -> client.index(5L));
        assertTrue(ex.getRawStatusCode() == 503);
    }

    @Test
    void 关闭开关时不发请求() {
        props.setEnabled(false);
        client.index(5L);   // 没有任何 expectation，发请求就会失败
        server.verify();
    }
}
