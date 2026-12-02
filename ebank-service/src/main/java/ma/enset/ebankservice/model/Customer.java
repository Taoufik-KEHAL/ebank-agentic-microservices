package ma.enset.ebankservice.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Représentation d'un client, tel que renvoyé par l'API de customer-service.
 * Ce n'est pas une entité JPA : ebank-service ne stocke pas les clients.
 *
 * @author Taoufik KEHAL
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Customer {
    private Long id;
    private String name;
    private String email;
}