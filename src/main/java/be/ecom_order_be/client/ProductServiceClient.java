package be.ecom_order_be.client;

import be.ecom_order_be.dto.request.ValidateProducStockCountRequest;
import be.ecom_order_be.dto.response.DashboardSummaryResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class ProductServiceClient {
    private final RestClient restClient;

    public ProductServiceClient(RestClient.Builder restClientBuilder,
                                @Value("${services.product.url}") String productServiceUrl) {
        this.restClient = restClientBuilder.clone()
                .baseUrl(productServiceUrl)  // direct URL, no Eureka lookup
                .build();
    }

    public String validateProductInStock(ValidateProducStockCountRequest request) {
        return restClient.post()
                .uri("/api/products/check-products-quantity")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(String.class);
    }

    /** Products per category. The caller's token is forwarded; the product service verifies it. */
    public List<DashboardSummaryResponse.CategoryCount> getCategoryCounts(String authHeader) {
        List<DashboardSummaryResponse.CategoryCount> counts = restClient.get()
                .uri("/api/products/category-counts")
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return counts != null ? counts : List.of();
    }
}
