package ma.enset.gatewayservice;

import com.github.tomakehurst.wiremock.client.WireMock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.wiremock.AutoConfigureWireMock;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:${wiremock.server.port}",
                "spring.cloud.discovery.client.simple.instances.ebank-service[0].uri=http://localhost:${wiremock.server.port}"
        })
@AutoConfigureWireMock(port = 0)
class GatewayRoutingIT {

    @Autowired
    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        WireMock.reset();
    }

    @Test
    void shouldRouteCustomersToCustomerService() {
        stubFor(get(urlEqualTo("/customers"))
                .willReturn(okJson("[{\"id\":1,\"name\":\"Taoufik\"}]")));

        webTestClient.get().uri("/customers")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].name").isEqualTo("Taoufik");

        verify(1, getRequestedFor(urlEqualTo("/customers")));
    }

    @Test
    void shouldRouteCustomerByIdWithUnchangedPath() {
        stubFor(get(urlEqualTo("/customers/1"))
                .willReturn(okJson("{\"id\":1,\"name\":\"Taoufik\"}")));

        webTestClient.get().uri("/customers/1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(1);

        verify(1, getRequestedFor(urlEqualTo("/customers/1")));
    }

    @Test
    void shouldRouteAccountsToEbankService() {
        stubFor(get(urlEqualTo("/accounts"))
                .willReturn(okJson("[{\"id\":\"abc\",\"currency\":\"MAD\"}]")));

        webTestClient.get().uri("/accounts")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].currency").isEqualTo("MAD");

        verify(1, getRequestedFor(urlEqualTo("/accounts")));
    }

    @Test
    void shouldForwardNotFoundFromService() {
        stubFor(get(urlEqualTo("/customers/99"))
                .willReturn(aResponse().withStatus(404).withBody("Client introuvable : 99")));

        webTestClient.get().uri("/customers/99")
                .exchange()
                .expectStatus().isNotFound()
                .expectBody(String.class).isEqualTo("Client introuvable : 99");
    }

    @Test
    void shouldReturnNotFoundWhenNoRouteMatches() {
        webTestClient.get().uri("/unknown")
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NOT_FOUND);

        verify(0, anyRequestedFor(anyUrl()));
    }
}
