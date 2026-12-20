package ma.enset.ebankservice.exception;

public class CustomerServiceUnavailableException extends RuntimeException {

    public CustomerServiceUnavailableException(Throwable cause) {
        super("Le service client est indisponible, réessayez plus tard", cause);
    }
}
