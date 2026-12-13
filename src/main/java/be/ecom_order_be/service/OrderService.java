package be.ecom_order_be.service;

import be.ecom_order_be.client.PaymentServiceClient;
import be.ecom_order_be.client.ProductServiceClient;
import be.ecom_order_be.client.UserServiceClient;
import be.ecom_order_be.dto.request.CreatePaymentIntentRequest;
import be.ecom_order_be.dto.request.MarkOrderPaidRequest;
import be.ecom_order_be.dto.request.OrderRequest;
import be.ecom_order_be.dto.request.ProductStockItem;
import be.ecom_order_be.dto.request.ValidateProducStockCountRequest;
import be.ecom_order_be.dto.response.AdminOrderResponse;
import be.ecom_order_be.dto.response.DashboardSummaryResponse;
import be.ecom_order_be.dto.response.OrderHistoryResponse;
import be.ecom_order_be.dto.response.OrderItemResponse;
import be.ecom_order_be.dto.response.OrderResponse;
import be.ecom_order_be.dto.response.PaymentIntentResponse;
import be.ecom_order_be.dto.response.ShippingAddressResponse;
import be.ecom_order_be.kafka.OrderEventPublisher;
import be.ecom_order_be.model.DeliveryStatus;
import be.ecom_order_be.model.Order;
import be.ecom_order_be.model.OrderItem;
import be.ecom_order_be.model.ShippingAddress;
import be.ecom_order_be.repository.OrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourapp.events.order.OrderPlacedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final ProductServiceClient productServiceClient;
    private final UserServiceClient userServiceClient;
    private final PaymentServiceClient paymentServiceClient;
    private final OrderEventPublisher orderEventPublisher;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public List<OrderHistoryResponse> getOrderHistory(String authHeader) {
        String userId = extractUserIdFromToken(authHeader);
        log.info("Fetching order history for userId: {}", userId);
        return orderRepository.findByUserId(userId).stream().map(order -> {
            OrderHistoryResponse r = new OrderHistoryResponse();
            r.setId(order.getId());
            r.setCreatedAt(order.getCreatedAt());
            r.setTotalPrice(order.getTotalPrice());
            r.setPaid(order.isPaid());
            r.setPaidAt(order.getPaidAt());
            r.setDeliveryStatus(order.getDeliveryStatus());
            r.setDelivered(order.getDeliveryStatus() == DeliveryStatus.DELIVERED);
            r.setDeliveredAt(order.getDeliveredAt());
            return r;
        }).collect(Collectors.toList());
    }

    /**
     * Figures for the admin dashboard. Order totals come from this service's database; the user
     * count and per-category product counts come from the user and product services, which also
     * verify the caller's token (this service does not check signatures itself).
     * Totals cover every order, paid or not.
     */
    public DashboardSummaryResponse getDashboardSummary(String authHeader) {
        long numUsers = callDownstream("user", () -> userServiceClient.countUsers(authHeader));
        List<DashboardSummaryResponse.CategoryCount> categories =
                callDownstream("product", () -> productServiceClient.getCategoryCounts(authHeader));

        List<DashboardSummaryResponse.DailySale> daily = orderRepository.findDailySales().stream()
                .map(d -> new DashboardSummaryResponse.DailySale(d.getId(), d.getSales() != null ? d.getSales() : 0d))
                .collect(Collectors.toList());

        return new DashboardSummaryResponse(
                List.of(new DashboardSummaryResponse.UserCount(numUsers)),
                List.of(new DashboardSummaryResponse.OrderTotals(orderRepository.count(), orderRepository.sumTotalPrice())),
                daily,
                categories);
    }

    /**
     * Every order, newest first, for the admin order list. Orders store the user's email; names
     * are looked up in one call to the user service (which also verifies the caller's token).
     */
    public List<AdminOrderResponse> getAllOrders(String authHeader) {
        List<OrderRepository.OrderListRow> rows = orderRepository.findAllForAdminList();
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<String> emails = rows.stream()
                .map(OrderRepository.OrderListRow::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, String> names = emails.isEmpty() ? Map.of()
                : callDownstream("user", () -> userServiceClient.getNamesByEmail(emails, authHeader));

        return rows.stream().map(row -> {
            AdminOrderResponse r = new AdminOrderResponse();
            r.setId(row.getId());
            String name = row.getUserId() != null ? names.get(row.getUserId()) : null;
            r.setUser(name != null ? new AdminOrderResponse.OrderUser(name) : null);
            r.setCreatedAt(row.getCreatedAt());
            r.setTotalPrice(row.getTotalPrice());
            r.setPaid(row.getPaid());
            r.setPaidAt(row.getPaidAt());
            r.setDeliveryStatus(row.getDeliveryStatus());
            r.setDelivered(row.getDeliveryStatus() == DeliveryStatus.DELIVERED);
            r.setDeliveredAt(row.getDeliveredAt());
            return r;
        }).collect(Collectors.toList());
    }

    // A rejected token (401/403) is passed back to the caller as-is; any other failure is a 502.
    private <T> T callDownstream(String service, Supplier<T> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
                throw new ResponseStatusException(e.getStatusCode(), "Not authorized");
            }
            log.error("{} service rejected dashboard summary request: {}", service, e.getStatusCode(), e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to load dashboard figures from the " + service + " service");
        } catch (Exception e) {
            log.error("{} service call failed for dashboard summary", service, e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to load dashboard figures from the " + service + " service");
        }
    }

    private String extractUserIdFromToken(String authHeader) {
        try {
            String token = authHeader.replace("Bearer ", "");
            String payload = token.split("\\.")[1];
            byte[] decoded = Base64.getUrlDecoder().decode(payload);
            JsonNode claims = objectMapper.readTree(decoded);
            log.info("JWT claims: {}", claims);
            JsonNode idNode = claims.get("sub");
            return idNode != null ? idNode.asText() : null;
        } catch (Exception e) {
            log.debug("JWT claims: {} error");
            throw new RuntimeException("Invalid token");
        }
    }

    @Transactional
    public OrderResponse createOrder(OrderRequest request, String authHeader) {

        ValidateProducStockCountRequest validateRequest = new ValidateProducStockCountRequest();
        validateRequest.setOrderItems(
            request.getOrderItems().stream().map(item -> {
                ProductStockItem stockItem = new ProductStockItem();
                stockItem.setId(item.getId());
                stockItem.setQuantity(item.getQuantity());
                stockItem.setName(item.getName());
                return stockItem;
            }).collect(Collectors.toList())
        );
        String validate = productServiceClient.validateProductInStock(validateRequest);
        if (!"Stock validation successful".equals(validate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, validate);
        }
        String userId = extractUserIdFromToken(authHeader);
        ShippingAddress shippingAddress = new ShippingAddress();
        shippingAddress.setFullName(request.getShippingAddress().getFullName());
        shippingAddress.setAddress(request.getShippingAddress().getAddress());
        shippingAddress.setCity(request.getShippingAddress().getCity());
        shippingAddress.setPostalCode(request.getShippingAddress().getPostalCode());

        Order order = new Order();
        order.setUserId(userId);
        order.setShippingAddress(shippingAddress);
        order.setPaymentMethod(request.getPaymentMethod());
        order.setItemsPrice(request.getItemsPrice());
        order.setShippingPrice(request.getShippingPrice());
        order.setTax(request.getTax());
        order.setTotalPrice(request.getTotalPrice());

        List<OrderItem> items = request.getOrderItems().stream().map(itemReq -> {
            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProductId(itemReq.getId());
            item.setSlug(itemReq.getSlug());
            item.setImage(itemReq.getImage());
            item.setName(itemReq.getName());
            item.setRating(itemReq.getRating());
            item.setNumReviews(itemReq.getNumReviews());
            item.setPrice(itemReq.getPrice());
            item.setCountInStock(itemReq.getCountInStock());
            item.setCategory(itemReq.getCategory());
            item.setDescription(itemReq.getDescription());
            item.setQuantity(itemReq.getQuantity());
            return item;
        }).collect(Collectors.toList());
        order.setOrderItems(items);

        // Saved once (without a payment intent yet) to obtain the generated order id, which is
        // needed to correlate the payment intent with this order. If payment-intent creation
        // below fails, the exception rolls back this insert since the method is @Transactional.
        Order savedOrder = orderRepository.save(order);

        CreatePaymentIntentRequest paymentIntentRequest = new CreatePaymentIntentRequest();
        paymentIntentRequest.setOrderId(savedOrder.getId().toString());
        paymentIntentRequest.setAmount(savedOrder.getTotalPrice());
        paymentIntentRequest.setCurrency("INR");
        PaymentIntentResponse paymentIntent;
        try {
            paymentIntent = paymentServiceClient.createPaymentIntent(paymentIntentRequest);
        } catch (Exception e) {
            log.error("Failed to create payment intent for order {}", savedOrder.getId(), e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to start payment for this order, please try again");
        }

        savedOrder.setPaymentIntentId(paymentIntent.getId());
        savedOrder.setClientSecret(paymentIntent.getClientSecret());
        Order finalOrder = orderRepository.save(savedOrder);

        orderEventPublisher.publishOrderPlaced(toOrderPlacedEvent(finalOrder, userId));

        return mapToResponse(finalOrder);
    }

    private OrderPlacedEvent toOrderPlacedEvent(Order order, String userId) {
        List<com.yourapp.events.common.OrderItem> eventItems = order.getOrderItems().stream()
                .map(item -> new com.yourapp.events.common.OrderItem(
                        item.getProductId().toString(),
                        item.getName(),
                        item.getQuantity(),
                        BigDecimal.valueOf(item.getPrice())
                )).collect(Collectors.toList());

        return new OrderPlacedEvent(
                UUID.randomUUID(),
                Instant.now(),
                order.getId().toString(),
                userId,
                eventItems,
                BigDecimal.valueOf(order.getTotalPrice()),
                "INR"
        );
    }

    public OrderResponse getOrderDetail(Long id, String authHeader) {
        String userId = extractUserIdFromToken(authHeader);
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!order.getUserId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this order");
        }
        return mapToResponse(order);
    }

    public void markOrderPaid(Long id, MarkOrderPaidRequest request) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (order.isPaid()) {
            return;
        }
        order.setPaid(true);
        order.setPaidAt(LocalDateTime.now());
        orderRepository.save(order);
        log.info("Order {} marked paid via payment intent {}", id, request.getPaymentIntentId());
    }

    /**
     * Marks a paid order as delivered. Repeating the call on a delivered order is a no-op, so a
     * double click or retry is harmless. Unpaid or cancelled orders cannot be delivered.
     */
    @Transactional
    public OrderResponse deliverOrder(Long id) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (order.getDeliveryStatus() == DeliveryStatus.DELIVERED) {
            return mapToResponse(order);
        }
        if (order.getDeliveryStatus() == DeliveryStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled orders cannot be delivered");
        }
        if (!order.isPaid()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order must be paid before it can be delivered");
        }
        order.setDeliveryStatus(DeliveryStatus.DELIVERED);
        order.setDeliveredAt(LocalDateTime.now());
        Order saved = orderRepository.save(order);
        log.info("Order {} marked delivered", id);
        return mapToResponse(saved);
    }

    /**
     * Deletes an unpaid order and its items. Paid orders are kept, because they are the record of a
     * completed payment (needed for refunds, disputes and accounting).
     */
    @Transactional
    public void deleteOrder(Long id) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (order.isPaid()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Paid orders cannot be deleted");
        }
        orderRepository.delete(order);  // order_items go with it (cascade + orphanRemoval)
        log.info("Order {} deleted", id);
    }

    private OrderResponse mapToResponse(Order order) {
        OrderResponse response = new OrderResponse();
        response.setId(order.getId());

        ShippingAddressResponse sa = new ShippingAddressResponse();
        sa.setFullName(order.getShippingAddress().getFullName());
        sa.setAddress(order.getShippingAddress().getAddress());
        sa.setCity(order.getShippingAddress().getCity());
        sa.setPostalCode(order.getShippingAddress().getPostalCode());
        response.setShippingAddress(sa);

        response.setPaymentMethod(order.getPaymentMethod());
        response.setItemsPrice(order.getItemsPrice());
        response.setShippingPrice(order.getShippingPrice());
        response.setTax(order.getTax());
        response.setTotalPrice(order.getTotalPrice());
        response.setPaid(order.isPaid());
        response.setPaidAt(order.getPaidAt());
        response.setDeliveryStatus(order.getDeliveryStatus());
        response.setDelivered(order.getDeliveryStatus() == DeliveryStatus.DELIVERED);
        response.setDeliveredAt(order.getDeliveredAt());
        response.setCreatedAt(order.getCreatedAt());
        response.setPaymentIntentId(order.getPaymentIntentId());
        response.setClientSecret(order.getClientSecret());

        response.setOrderItems(order.getOrderItems().stream().map(item -> {
            OrderItemResponse itemResponse = new OrderItemResponse();
            itemResponse.setId(item.getId());
            itemResponse.setProductId(item.getProductId());
            itemResponse.setSlug(item.getSlug());
            itemResponse.setImage(item.getImage());
            itemResponse.setName(item.getName());
            itemResponse.setPrice(item.getPrice());
            itemResponse.setQuantity(item.getQuantity());
            return itemResponse;
        }).collect(Collectors.toList()));

        return response;
    }
}
