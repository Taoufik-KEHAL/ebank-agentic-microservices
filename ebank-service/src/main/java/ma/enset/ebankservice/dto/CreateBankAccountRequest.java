package ma.enset.ebankservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import ma.enset.ebankservice.entity.AccountType;

import java.math.BigDecimal;

public record CreateBankAccountRequest(

        @NotNull(message = "Le client est obligatoire")
        Long customerId,

        @NotNull(message = "Le solde initial est obligatoire")
        @PositiveOrZero(message = "Le solde initial doit être positif ou nul")
        BigDecimal balance,

        @NotBlank(message = "La devise est obligatoire")
        @Pattern(regexp = "[A-Z]{3}", message = "La devise doit contenir 3 lettres majuscules (ex. : MAD)")
        String currency,

        @NotNull(message = "Le type de compte est obligatoire")
        AccountType accountType
) {
}
