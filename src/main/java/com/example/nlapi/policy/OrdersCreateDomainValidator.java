package com.example.nlapi.policy;

import com.example.nlapi.persistence.DemoAddressRepository;
import com.example.nlapi.persistence.DemoProductEntity;
import com.example.nlapi.persistence.DemoProductRepository;
import com.example.nlapi.security.CallerContext;
import com.example.nlapi.security.CryptoHashUtils;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class OrdersCreateDomainValidator implements DomainValidator {

    private final DemoProductRepository productRepository;
    private final DemoAddressRepository addressRepository;

    public OrdersCreateDomainValidator(DemoProductRepository productRepository,
                                       DemoAddressRepository addressRepository) {
        this.productRepository = productRepository;
        this.addressRepository = addressRepository;
    }

    @Override
    public String supportedCapabilityId() {
        return "orders.create";
    }

    @Override
    public DomainValidationResult validateAndCapturePreconditions(CallerContext caller, Map<String, Object> args) {
        List<FieldViolation> violations = new ArrayList<>();
        String productId = String.valueOf(args.get("productId"));
        int quantity = ((Number) args.get("quantity")).intValue();
        String deliveryAddressId = String.valueOf(args.get("deliveryAddressId"));

        DemoProductEntity product = productRepository.findById(productId).orElse(null);
        if (product == null || !product.isActive()) {
            violations.add(new FieldViolation("productId", "PRODUCT_NOT_FOUND", "Product '" + productId + "' is unavailable."));
        } else if (product.getStockQuantity() < quantity) {
            violations.add(new FieldViolation("quantity", "INSUFFICIENT_STOCK",
                    "Requested quantity (" + quantity + ") exceeds available inventory (" + product.getStockQuantity() + ")."));
        }

        boolean addrExists = addressRepository
                .findByAddressIdAndTenantIdAndPrincipalId(deliveryAddressId, caller.tenantId(), caller.principalId())
                .isPresent();
        if (!addrExists) {
            violations.add(new FieldViolation("deliveryAddressId", "ADDRESS_INVALID", "Delivery address is not valid for this caller."));
        }

        if (!violations.isEmpty()) {
            return DomainValidationResult.fail(violations);
        }

        BigDecimal estimatedTotal = product.getUnitPrice().multiply(BigDecimal.valueOf(quantity));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("productId", product.getProductId());
        meta.put("productName", product.getName());
        meta.put("unitPrice", product.getUnitPrice().toPlainString());
        meta.put("quantity", quantity);
        meta.put("estimatedTotal", estimatedTotal.toPlainString());
        meta.put("currency", product.getCurrency());
        meta.put("stockAvailable", product.getStockQuantity() >= quantity);

        String preconditionHash = CryptoHashUtils.sha256(CryptoHashUtils.canonicalJson(Map.of(
                "productId", product.getProductId(),
                "unitPrice", product.getUnitPrice().toPlainString(),
                "currency", product.getCurrency(),
                "active", product.isActive(),
                "stockSufficient", product.getStockQuantity() >= quantity
        )));

        return DomainValidationResult.ok(new PreconditionSnapshot(preconditionHash, meta));
    }
}
