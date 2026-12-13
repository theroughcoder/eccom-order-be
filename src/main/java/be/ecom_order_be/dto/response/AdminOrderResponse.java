package be.ecom_order_be.dto.response;

import be.ecom_order_be.model.DeliveryStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * One row of the admin order list (ecom-frontend OrderListScreen). user is null when the
 * ordering account no longer exists; the screen then shows "DELETED USER".
 */
@Data
public class AdminOrderResponse {
    private Long id;
    private OrderUser user;
    private LocalDateTime createdAt;
    private double totalPrice;
    private boolean isPaid;
    private LocalDateTime paidAt;
    private DeliveryStatus deliveryStatus;
    private boolean isDelivered;
    private LocalDateTime deliveredAt;

    public record OrderUser(String name) {}

    // Same as OrderHistoryResponse: keep the "is" prefix in JSON (isPaid/isDelivered).
    @JsonProperty("isPaid")
    public boolean isPaid() {
        return isPaid;
    }

    @JsonProperty("isDelivered")
    public boolean isDelivered() {
        return isDelivered;
    }
}
