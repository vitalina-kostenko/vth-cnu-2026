package ua.cdu.edu.fotius.fspm.valorant.rank.infrastructure.rest;

import io.micronaut.context.annotation.Value;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Inject;

@Controller("/api/v1")
public class HealthController {

    private final String serviceName;

    @Inject
    public HealthController(@Value("${micronaut.application.name:rank-calculator-service}") String serviceName) {
        this.serviceName = serviceName;
    }

    @Serdeable
    public record HealthResponse(String status, String service, String database) {}

    @Get("/health")
    public HttpResponse<HealthResponse> health() {
        return HttpResponse.ok(new HealthResponse("UP", serviceName, "N/A"));
    }
}
