package com.example.nlapi.execution;

import com.example.nlapi.persistence.DemoOrderEntity;
import com.example.nlapi.persistence.DemoOrderRepository;
import com.example.nlapi.persistence.DemoProductEntity;
import com.example.nlapi.persistence.DemoProductRepository;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OrdersCreateAdapter implements CapabilityAdapter {

    private final DemoOrderRepository orderRepository;
    private final DemoProductRepository productRepository;

    public OrdersCreateAdapter(DemoOrderRepository orderRepository,
                               DemoProductRepository productRepository) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
    }

    @Override
    public String adapterKey() {
        return "ordersCreateAdapter";
    }

    @Override
    @Transactional
    public AdapterExecutionResult execute(ExecutionContext ctx, Map<String, Object> arguments) {
        Optional<DemoOrderEntity> existing = orderRepository.findByDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey());
        if (existing.isPresent()) {
            return new AdapterExecutionResult(existing.get().getOrderId(), toPayload(existing.get()));
        }

        String productId = String.valueOf(arguments.get("productId"));
        int quantity = ((Number) arguments.get("quantity")).intValue();
        String deliveryType = String.valueOf(arguments.get("deliveryType"));
        String deliveryAddressId = String.valueOf(arguments.get("deliveryAddressId"));

        DemoProductEntity product = productRepository.findById(productId)
                .orElseThrow(() -> new NlApiException(NlErrorCode.NL_010, "Product no longer available.", ctx.requestId()));
        if (product.getStockQuantity() < quantity) {
            throw new NlApiException(NlErrorCode.NL_012, "Insufficient stock at execution time.", ctx.requestId());
        }

        product.setStockQuantity(product.getStockQuantity() - quantity);
        productRepository.save(product);

        DemoOrderEntity order = new DemoOrderEntity();
        order.setOrderId("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setTenantId(ctx.tenantId());
        order.setPrincipalId(ctx.principalId());
        order.setProductId(productId);
        order.setQuantity(quantity);
        order.setDeliveryType(deliveryType);
        order.setDeliveryAddressId(deliveryAddressId);
        order.setTotalAmount(product.getUnitPrice().multiply(BigDecimal.valueOf(quantity)));
        order.setCurrency(product.getCurrency());
        order.setOrderStatus("CREATED");
        order.setDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey());
        order.setCreatedAt(OffsetDateTime.now());
        orderRepository.save(order);

        return new AdapterExecutionResult(order.getOrderId(), toPayload(order));
    }

    @Override
    public ReconciliationResult reconcile(ExecutionContext ctx) {
        return orderRepository.findByDownstreamIdempotencyKey(ctx.downstreamIdempotencyKey())
                .map(o -> ReconciliationResult.succeeded(o.getOrderId(), toPayload(o)))
                .orElseGet(ReconciliationResult::notApplied);
    }

    private static Map<String, Object> toPayload(DemoOrderEntity o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", o.getOrderId());
        m.put("orderStatus", o.getOrderStatus());
        m.put("productId", o.getProductId());
        m.put("quantity", o.getQuantity());
        m.put("deliveryType", o.getDeliveryType());
        m.put("deliveryAddressId", o.getDeliveryAddressId());
        m.put("totalAmount", o.getTotalAmount());
        m.put("currency", o.getCurrency());
        return m;
    }
}
