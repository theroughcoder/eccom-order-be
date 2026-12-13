package be.ecom_order_be.repository;

import be.ecom_order_be.model.DeliveryStatus;
import be.ecom_order_be.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {
    List<Order> findByUserId(String userId);

    @Query("SELECT COALESCE(SUM(o.totalPrice), 0) FROM Order o")
    double sumTotalPrice();

    // One row per calendar day that has orders, oldest first; id is the day as YYYY-MM-DD.
    @Query(value = "SELECT to_char(created_at, 'YYYY-MM-DD') AS id, SUM(total_price) AS sales " +
                   "FROM orders GROUP BY 1 ORDER BY 1",
           nativeQuery = true)
    List<DailySales> findDailySales();

    // Only the columns the admin list shows, newest first; avoids loading every order's items.
    @Query("SELECT o.id AS id, o.userId AS userId, o.createdAt AS createdAt, o.totalPrice AS totalPrice, " +
           "o.isPaid AS paid, o.paidAt AS paidAt, o.deliveryStatus AS deliveryStatus, o.deliveredAt AS deliveredAt " +
           "FROM Order o ORDER BY o.createdAt DESC, o.id DESC")
    List<OrderListRow> findAllForAdminList();

    interface OrderListRow {
        Long getId();
        String getUserId();
        LocalDateTime getCreatedAt();
        double getTotalPrice();
        boolean getPaid();
        LocalDateTime getPaidAt();
        DeliveryStatus getDeliveryStatus();
        LocalDateTime getDeliveredAt();
    }

    interface DailySales {
        String getId();
        Double getSales();
    }
}
