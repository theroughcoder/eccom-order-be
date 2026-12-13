package be.ecom_order_be.controller;

import be.ecom_order_be.dto.request.MarkOrderPaidRequest;
import be.ecom_order_be.dto.request.OrderRequest;
import be.ecom_order_be.dto.response.AdminOrderResponse;
import be.ecom_order_be.dto.response.DashboardSummaryResponse;
import be.ecom_order_be.dto.response.OrderHistoryResponse;
import be.ecom_order_be.dto.response.OrderResponse;
import be.ecom_order_be.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @GetMapping("/history")
    public List<OrderHistoryResponse> getOrderHistory(@RequestHeader("Authorization") String authHeader) {
        return orderService.getOrderHistory(authHeader);
    }

    // Admin order list: every order, newest first.
    @GetMapping
    public List<AdminOrderResponse> getAllOrders(@RequestHeader("Authorization") String authHeader) {
        return orderService.getAllOrders(authHeader);
    }

    // Declared before /{id} for readability; Spring already prefers this literal path over the pattern.
    @GetMapping("/summary")
    public DashboardSummaryResponse getDashboardSummary(@RequestHeader("Authorization") String authHeader) {
        return orderService.getDashboardSummary(authHeader);
    }

    @GetMapping("/{id}")
    public OrderResponse getOrderDetail(@RequestHeader("Authorization") String authHeader,
                                         @PathVariable Long id) {
        return orderService.getOrderDetail(id, authHeader);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse createOrder(@RequestHeader("Authorization") String authHeader,
                                     @RequestBody OrderRequest request) {
        return orderService.createOrder(request, authHeader);
    }

    // Admin: mark a paid order as delivered. Returns the updated order.
    // The Authorization header is required like the other order endpoints, but not yet checked for an admin role.
    @PutMapping("/{id}/deliver")
    public OrderResponse deliverOrder(@RequestHeader("Authorization") String authHeader,
                                      @PathVariable Long id) {
        return orderService.deliverOrder(id);
    }

    // Admin: delete an unpaid order. 204 on success, 409 if the order is paid.
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteOrder(@RequestHeader("Authorization") String authHeader,
                            @PathVariable Long id) {
        orderService.deleteOrder(id);
    }

    @PutMapping("/{id}/pay")
    public void markOrderPaid(@PathVariable Long id, @RequestBody MarkOrderPaidRequest request) {
        orderService.markOrderPaid(id, request);
    }
}
