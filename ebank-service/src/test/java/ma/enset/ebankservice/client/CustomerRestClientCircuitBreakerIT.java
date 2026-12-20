package ma.enset.ebankservice.client;

import com.github.tomakehurst.wiremock.client.WireMock;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import ma.enset.ebankservice.model.Customer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.wiremock.AutoConfigureWireMock;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;


@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:${wiremock.server.port}"
})
@AutoConfigureWireMock(port = 0)
class CustomerRestClientCircuitBreakerIT {

    @Autowired
    private CustomerRestClient customerRestClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private CircuitBreaker circuitBreaker;

    @BeforeEach
    void setUp() {
        WireMock.reset();
        circuitBreaker = circuitBreakerRegistry.circuitBreaker("customerService");
        circuitBreaker.reset();
    }

    @Test
    void shouldReturnRealCustomerWhenServiceResponds() {
        // Given
        stubFor(get(urlEqualTo("/customers/1")).willReturn(aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        {"id": 1, "name": "Taoufik", "email": "taoufik@gmail.com"}
                        """)));

        // When
        Customer customer = customerRestClient.findCustomerById(1L);

        // Then
        assertThat(customer.getName()).isEqualTo("Taoufik");
        assertThat(customer.getEmail()).isEqualTo("taoufik@gmail.com");
    }

    @Test
    void shouldReturnNotFoundFallbackWithoutCountingFailure() {
        // Given
        stubFor(get(urlEqualTo("/customers/99")).willReturn(aResponse().withStatus(404)));

        // When
        Customer customer = customerRestClient.findCustomerById(99L);

        // Then
        assertThat(customer.getName()).isEqualTo("Client introuvable");
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void shouldReturnUnavailableFallbackAndCountFailureWhenServiceFails() {
        // Given
        stubFor(get(urlEqualTo("/customers/1")).willReturn(aResponse().withStatus(500)));

        // When
        Customer customer = customerRestClient.findCustomerById(1L);

        // Then
        assertThat(customer.getName()).isEqualTo("Non disponible");
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    void shouldOpenCircuitAndStopCallingServiceAfterRepeatedFailures() {
        // Given
        stubFor(get(urlMatching("/customers/.*")).willReturn(aResponse().withStatus(500)));

        // When : 5 échecs, soit le minimum requis, avec 100 % d'échec
        for (long id = 1; id <= 5; id++) {
            customerRestClient.findCustomerById(id);
        }

        // Then : le disjoncteur est ouvert
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // When : un nouvel appel, disjoncteur ouvert
        Customer customer = customerRestClient.findCustomerById(6L);

        // Then : réponse de secours, sans aucune requête vers le serveur
        assertThat(customer.getName()).isEqualTo("Non disponible");
        verify(5, getRequestedFor(urlMatching("/customers/.*")));
    }
}
