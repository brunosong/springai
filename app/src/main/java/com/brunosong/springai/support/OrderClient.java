package com.brunosong.springai.support;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** 주문 MCP 서버를 "코드가" 부르는 창구. 모델에게 MCP 도구를 그대로 주지 않는다 */
@Slf4j
@Component
public class OrderClient {

    private final List<McpSyncClient> clients;
    private final JsonMapper json = JsonMapper.builder().build();

    public OrderClient(List<McpSyncClient> clients) {
        this.clients = clients;
    }

    public List<OrderInfo> findOrders(String customerId) {
        String text = call("findOrders", Map.of("customerId", customerId));
        return json.readValue(text, new TypeReference<List<OrderInfo>>() {});
    }

    /** 없거나 남의 주문이면 빈 값 */
    public Optional<OrderInfo> getOrder(String customerId, String orderId) {
        try {
            Map<String, Object> stringMap = Map.of("customerId", customerId, "orderId", orderId);
            String text = call("getOrderDetail", stringMap);
            return Optional.of(json.readValue(text, OrderInfo.class));
        } catch (OrderException e) {
            return Optional.empty();
        }
    }

    /** 승인된 환불만 여기로 온다. 같은 requestKey 로 다시 부르면 서버가 처음 결과를 돌려준다 */
    public String refund(String customerId, String orderId, String requestKey) {
        return call("refundOrder", Map.of("customerId", customerId, "orderId", orderId, "requestId", requestKey));
    }

    private String call(String tool, Map<String, Object> args) {
        // 여기서 직접 MCP 서버에 도구를 부른다.
        McpSchema.CallToolResult result = clients.getFirst()
                .callTool(McpSchema.CallToolRequest.builder(tool).arguments(args).build());

        String text = result.content().stream()
                .filter(c -> c instanceof McpSchema.TextContent)
                .map(c -> ((McpSchema.TextContent) c).text())
                .collect(Collectors.joining());

        log.info("[order] {}{} → {}", tool, args, text.length() > 200 ? text.substring(0, 200) + "…" : text);

        if (Boolean.TRUE.equals(result.isError())) {
            throw new OrderException(text.lines().findFirst().orElse(text));
        }
        return text;
    }

    public static class OrderException extends RuntimeException {
        public OrderException(String message) {
            super(message);
        }
    }
}
