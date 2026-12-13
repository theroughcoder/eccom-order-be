package be.ecom_order_be.dto.response;

import java.util.List;

/**
 * Admin dashboard figures, shaped the way ecom-frontend's DashboardScreen reads them:
 * users[0].numUsers, orders[0].numOrders / totalSales, dailyOrders[].id / sales,
 * productCategories[].id / count.
 */
public record DashboardSummaryResponse(
        List<UserCount> users,
        List<OrderTotals> orders,
        List<DailySale> dailyOrders,
        List<CategoryCount> productCategories) {

    public record UserCount(long numUsers) {}

    public record OrderTotals(long numOrders, double totalSales) {}

    public record DailySale(String id, double sales) {}

    public record CategoryCount(String id, long count) {}
}
