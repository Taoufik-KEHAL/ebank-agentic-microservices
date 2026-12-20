package ma.enset.ebankservice.client;

import feign.FeignException;
import ma.enset.ebankservice.model.Customer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;


class CustomerRestClientFallbackTest {

    // Implémentation minimale de l'interface : seule la méthode abstraite
    // findCustomerById doit être fournie, et elle n'est jamais appelée ici.
    CustomerRestClient client = new CustomerRestClient() {
        @Override
        public Customer findCustomerById(Long id) {
            throw new UnsupportedOperationException("Non utilisé dans ce test");
        }

        @Override
        public Customer getCustomerById(Long id) {
            throw new UnsupportedOperationException("Non utilisé dans ce test");
        }
    };

    @Test
    void shouldReturnUnavailableCustomerWhenServiceFails() {
        // When
        Customer customer = client.getDefaultCustomer(5L, new RuntimeException("Connexion refusée"));

        // Then
        assertThat(customer.getId()).isEqualTo(5L);
        assertThat(customer.getName()).isEqualTo("Non disponible");
        assertThat(customer.getEmail()).isNull();
    }

    @Test
    void shouldReturnNotFoundCustomerWhenCustomerDoesNotExist() {
        // Given
        FeignException.NotFound notFound = mock(FeignException.NotFound.class);

        // When
        Customer customer = client.getDefaultCustomer(99L, notFound);

        // Then
        assertThat(customer.getId()).isEqualTo(99L);
        assertThat(customer.getName()).isEqualTo("Client introuvable");
        assertThat(customer.getEmail()).isNull();
    }
}
