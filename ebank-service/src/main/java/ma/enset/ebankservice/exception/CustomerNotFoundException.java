package ma.enset.ebankservice.exception;

import lombok.Getter;

@Getter
public class CustomerNotFoundException extends RuntimeException {

    private final Long customerId;

    public CustomerNotFoundException(Long customerId) {
        super("Client introuvable : " + customerId);
        this.customerId = customerId;
    }
}
