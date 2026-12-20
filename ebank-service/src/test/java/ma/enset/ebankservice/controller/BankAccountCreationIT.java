package ma.enset.ebankservice.controller;

import com.github.tomakehurst.wiremock.client.WireMock;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import ma.enset.ebankservice.repository.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.contract.wiremock.AutoConfigureWireMock;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.cloud.discovery.client.simple.instances.customer-service[0].uri=http://localhost:${wiremock.server.port}"
})
@AutoConfigureMockMvc
@AutoConfigureWireMock(port = 0)
class BankAccountCreationIT {

    private static final String REQUEST_TEMPLATE = """
            {
              "customerId": %d,
              "balance": 5000.00,
              "currency": "MAD",
              "accountType": "CURRENT_ACCOUNT"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void setUp() {
        WireMock.reset();
        circuitBreakerRegistry.circuitBreaker("customerService").reset();
    }

    @Test
    void shouldCreateAccountWhenCustomerExists() throws Exception {
        stubFor(get(urlEqualTo("/customers/1"))
                .willReturn(okJson("{\"id\":1,\"name\":\"Taoufik\",\"email\":\"taoufik@gmail.com\"}")));
        long countBefore = bankAccountRepository.count();

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_TEMPLATE.formatted(1)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.customer.name").value("Taoufik"));

        assertThat(bankAccountRepository.count()).isEqualTo(countBefore + 1);
        verify(1, getRequestedFor(urlEqualTo("/customers/1")));
    }

    @Test
    void shouldReturn422AndCreateNothingWhenCustomerDoesNotExist() throws Exception {
        stubFor(get(urlEqualTo("/customers/99"))
                .willReturn(aResponse().withStatus(404)));
        long countBefore = bankAccountRepository.count();

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_TEMPLATE.formatted(99)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.customerId").value(99));

        assertThat(bankAccountRepository.count()).isEqualTo(countBefore);
        assertThat(circuitBreakerRegistry.circuitBreaker("customerService").getMetrics().getNumberOfFailedCalls())
                .isZero();
    }

    @Test
    void shouldReturn503AndCreateNothingWhenCustomerServiceFails() throws Exception {
        stubFor(get(urlEqualTo("/customers/1"))
                .willReturn(aResponse().withStatus(500)));
        long countBefore = bankAccountRepository.count();

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_TEMPLATE.formatted(1)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "10"));

        assertThat(bankAccountRepository.count()).isEqualTo(countBefore);
    }

    @Test
    void shouldReturn503WithoutCallingCustomerServiceWhenCircuitIsOpen() throws Exception {
        stubFor(get(urlEqualTo("/customers/1"))
                .willReturn(aResponse().withStatus(500)));

        for (int i = 0; i < 7; i++) {
            mockMvc.perform(post("/accounts")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(REQUEST_TEMPLATE.formatted(1)))
                    .andExpect(status().isServiceUnavailable());
        }

        verify(5, getRequestedFor(urlEqualTo("/customers/1")));
    }
}
