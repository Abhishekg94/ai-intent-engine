package com.example.nlapi.execution;

import com.example.nlapi.persistence.DemoOrderEntity;
import com.example.nlapi.persistence.DemoOrderRepository;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class OrdersGetStatusAdapter implements CapabilityAdapter {

    private final DemoOrderRepository orderRepository;

    public OrdersGetStatusAdapter(DemoOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Override
    public String adapterKey() {
        return "ordersGetStatusAdapter";
    }

    @Override
    public AdapterExecutionResult execute(ExecutionContext ctx, Map<String, Object> arguments) {
        String orderId = String.valueOf(arguments.get("orderId"));
        DemoOrderEntity order = orderRepository
                .findByOrderIdAndTenantIdAndPrincipalId(orderId, ctx.tenantId(), ctx.principalId())
                .orElseThrow(() -> new NlApiException(NlErrorCode.NL_006, "Caller is not authorized to access this order.", ctx.requestId()));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", order.getOrderId());
        result.put("orderStatus", order.getOrderStatus());
        result.put("productId", order.getProductId());
        result.put("quantity", order.getQuantity());
        result.put("deliveryType", order.getDeliveryType());
        result.put("deliveryAddressId", order.getDeliveryAddressId());
        result.put("totalAmount", order.getTotalAmount());
        result.put("currency", order.getCurrency());

        return new AdapterExecutionResult(order.getOrderId(), result);
    }
}
