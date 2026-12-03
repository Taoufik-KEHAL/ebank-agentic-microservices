package ma.enset.ebankservice.client;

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
@FeignClient(name = "customer-service", url = "${customer-service.url}")
public interface CustomerRestClient {

    @GetMapping("/customers/{id}")
    Customer findCustomerById(@PathVariable("id") Long id);
}