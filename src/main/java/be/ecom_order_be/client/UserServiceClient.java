package be.ecom_order_be.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class UserServiceClient {
    private final RestClient restClient;

    public UserServiceClient(RestClient.Builder restClientBuilder,
                             @Value("${services.user.url}") String userServiceUrl) {
        this.restClient = restClientBuilder.clone()
                .baseUrl(userServiceUrl)  // direct URL, no Eureka lookup
                .build();
    }

    /** Total registered users. The caller's token is forwarded; the user service verifies it. */
    public long countUsers(String authHeader) {
        Long count = restClient.get()
                .uri("/api/users/count")
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .retrieve()
                .body(Long.class);
        return count != null ? count : 0L;
    }

    /** Display names for the given emails; emails with no account are simply absent from the map. */
    public Map<String, String> getNamesByEmail(Collection<String> emails, String authHeader) {
        List<UserName> names = restClient.post()
                .uri("/api/users/names")
                .header(HttpHeaders.AUTHORIZATION, authHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .body(emails)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        if (names == null) {
            return Map.of();
        }
        return names.stream()
                .filter(n -> n.email() != null)
                .collect(Collectors.toMap(UserName::email, UserName::name, (a, b) -> a));
    }

    public record UserName(String email, String name) {}
}
