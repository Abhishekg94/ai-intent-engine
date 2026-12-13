package com.example.nlapi.execution;

import com.example.nlapi.persistence.DemoOrderEntity;
import com.example.nlapi.persistence.DemoOrderRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class OrdersSearchAdapter implements CapabilityAdapter {

    private final DemoOrderRepository orderRepository;

    public OrdersSearchAdapter(DemoOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public String adapterKey() {
        return "ordersSearchAdapter";
    }

    @Override
    public AdapterExecutionResult execute(ExecutionContext ctx, Map<String, Object> arguments) {
        List<DemoOrderEntity> orders = orderRepository
                .findByTenantIdAndPrincipalIdOrderByCreatedAtDesc(ctx.tenantId(), ctx.principalId());

        String statusFilter = arguments.get("status") != null ? String.valueOf(arguments.get("status")) : null;
        BigDecimal minAmount = arguments.get("minAmount") instanceof Number n
                ? BigDecimal.valueOf(n.doubleValue())
                : null;
        int limit = arguments.get("limit") instanceof Number n ? n.intValue() : 20;

        List<Map<String, Object>> matched = orders.stream()
                .filter(o -> statusFilter == null || o.getOrderStatus().equalsIgnoreCase(statusFilter))
                .filter(o -> minAmount == null || o.getTotalAmount().compareTo(minAmount) >= 0)
                .limit(limit)
                .map(OrdersSearchAdapter::toOrderSummary)
                .toList();

        return new AdapterExecutionResult("search-" + ctx.requestId(), Map.of(
                "count", matched.size(),
                "orders", matched
        ));
    }

    private static Map<String, Object> toOrderSummary(DemoOrderEntity o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", o.getOrderId());
        m.put("productId", o.getProductId());
        m.put("quantity", o.getQuantity());
        m.put("deliveryType", o.getDeliveryType());
        m.put("totalAmount", o.getTotalAmount());
        m.put("currency", o.getCurrency());
        m.put("orderStatus", o.getOrderStatus());
        return m;
    }
}
