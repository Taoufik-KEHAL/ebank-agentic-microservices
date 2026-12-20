package ma.enset.ebankservice.client;

import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import ma.enset.ebankservice.model.Customer;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Client HTTP déclaratif vers l'API de customer-service.
 * OpenFeign génère l'implémentation au démarrage.
 *
 * @author Taoufik KEHAL
 */
@FeignClient(name = "customer-service")
public interface CustomerRestClient {

    @GetMapping("/customers/{id}")
    @CircuitBreaker(name="customerService", fallbackMethod = "getDefaultCustomer")
    Customer findCustomerById(@PathVariable("id") Long id);

    @GetMapping("/customers/{id}")
    @CircuitBreaker(name = "customerService")
    Customer getCustomerById(@PathVariable("id") Long id);

    default Customer getDefaultCustomer(Long id, Exception exception) {
        return Customer.builder()
                .id(id)
                .name("Non disponible")
                .build();
    }

    default Customer getDefaultCustomer(Long id, FeignException.NotFound exception) {
        return Customer.builder()
                .id(id)
                .name("Client introuvable")
                .build();
    }
}
