package ma.enset.ebankservice.controller;

import ma.enset.ebankservice.dto.CreateBankAccountRequest;
import ma.enset.ebankservice.entity.AccountType;
import ma.enset.ebankservice.entity.BankAccount;
import ma.enset.ebankservice.exception.BankAccountNotFoundException;
import ma.enset.ebankservice.exception.CustomerServiceUnavailableException;
import ma.enset.ebankservice.service.BankAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import ma.enset.ebankservice.exception.CustomerNotFoundException;
/**
 * Tests de la couche web de BankAccountRestController, avec un service simulé.
 *
 * @author Taoufik KEHAL
 */
@WebMvcTest(BankAccountRestController.class)
class BankAccountRestControllerTest {

    private static final String ACCOUNT_ID = "a1b2c3d4-0000-0000-0000-000000000001";
    private static final String UNKNOWN_ID = "inconnu-0000";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BankAccountService bankAccountService;

    private BankAccount currentAccount;
    private BankAccount savingAccount;

    @BeforeEach
    void setUp() {
        currentAccount = BankAccount.builder()
                .id(ACCOUNT_ID)
                .createdAt(LocalDateTime.now())
                .balance(new BigDecimal("15000.00"))
                .currency("MAD")
                .accountType(AccountType.CURRENT_ACCOUNT)
                .customerId(1L)
                .build();

        savingAccount = BankAccount.builder()
                .id("a1b2c3d4-0000-0000-0000-000000000002")
                .createdAt(LocalDateTime.now())
                .balance(new BigDecimal("50000.00"))
                .currency("MAD")
                .accountType(AccountType.SAVING_ACCOUNT)
                .customerId(1L)
                .build();
    }

    @Test
    void shouldReturnAllAccounts() throws Exception {
        // Given
        when(bankAccountService.getAllAccounts()).thenReturn(List.of(currentAccount, savingAccount));

        // When / Then
        mockMvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].accountType").value("CURRENT_ACCOUNT"))
                .andExpect(jsonPath("$[1].accountType").value("SAVING_ACCOUNT"));
    }

    @Test
    void shouldReturnEmptyListWhenNoAccounts() throws Exception {
        // Given
        when(bankAccountService.getAllAccounts()).thenReturn(List.of());

        // When / Then
        mockMvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void shouldReturnAccountWhenIdExists() throws Exception {
        // Given
        when(bankAccountService.getAccountById(ACCOUNT_ID)).thenReturn(currentAccount);

        // When / Then
        mockMvc.perform(get("/accounts/{id}", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ACCOUNT_ID))
                .andExpect(jsonPath("$.accountType").value("CURRENT_ACCOUNT"))
                .andExpect(jsonPath("$.balance").value(15000.0))
                .andExpect(jsonPath("$.currency").value("MAD"))
                .andExpect(jsonPath("$.customerId").value(1));
    }

    @Test
    void shouldReturn404WhenAccountNotFound() throws Exception {
        // Given
        when(bankAccountService.getAccountById(UNKNOWN_ID))
                .thenThrow(new BankAccountNotFoundException(UNKNOWN_ID));

        // When / Then
        mockMvc.perform(get("/accounts/{id}", UNKNOWN_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Compte introuvable"))
                .andExpect(jsonPath("$.detail").value("Compte introuvable : inconnu-0000"))
                .andExpect(jsonPath("$.accountId").value("inconnu-0000"));
    }

    private static final String VALID_REQUEST = """
        {
          "customerId": 1,
          "balance": 5000.00,
          "currency": "MAD",
          "accountType": "CURRENT_ACCOUNT"
        }
        """;

    @Test
    void shouldReturn201WithLocationWhenAccountIsCreated() throws Exception {
        BankAccount created = BankAccount.builder()
                .id("nouveau-compte")
                .balance(new BigDecimal("5000.00"))
                .currency("MAD")
                .accountType(AccountType.CURRENT_ACCOUNT)
                .customerId(1L)
                .build();
        when(bankAccountService.createAccount(any(CreateBankAccountRequest.class))).thenReturn(created);

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/accounts/nouveau-compte"))
                .andExpect(jsonPath("$.id").value("nouveau-compte"))
                .andExpect(jsonPath("$.currency").value("MAD"));
    }

    @Test
    void shouldReturn400WithFieldErrorsWhenRequestIsInvalid() throws Exception {
        String invalidRequest = """
            {
              "balance": -10,
              "currency": "ma"
            }
            """;

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidRequest))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Requête invalide"))
                .andExpect(jsonPath("$.errors.customerId[0]").value("Le client est obligatoire"))
                .andExpect(jsonPath("$.errors.balance[0]").value("Le solde initial doit être positif ou nul"))
                .andExpect(jsonPath("$.errors.currency[0]").value("La devise doit contenir 3 lettres majuscules (ex. : MAD)"))
                .andExpect(jsonPath("$.errors.accountType[0]").value("Le type de compte est obligatoire"));

        verifyNoInteractions(bankAccountService);
    }

    @Test
    void shouldReturn400WhenAccountTypeIsUnknown() throws Exception {
        String unreadableRequest = VALID_REQUEST.replace("CURRENT_ACCOUNT", "GOLD_ACCOUNT");

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unreadableRequest))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Requête invalide"));

        verifyNoInteractions(bankAccountService);
    }

    @Test
    void shouldReturn422WhenCustomerDoesNotExist() throws Exception {
        when(bankAccountService.createAccount(any(CreateBankAccountRequest.class)))
                .thenThrow(new CustomerNotFoundException(99L));

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Client introuvable"))
                .andExpect(jsonPath("$.customerId").value(99));
    }

    @Test
    void shouldReturn503WithRetryAfterWhenCustomerServiceIsUnavailable() throws Exception {
        when(bankAccountService.createAccount(any(CreateBankAccountRequest.class)))
                .thenThrow(new CustomerServiceUnavailableException(new RuntimeException("Connection refused")));

        mockMvc.perform(post("/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REQUEST))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "10"))
                .andExpect(jsonPath("$.title").value("Service indisponible"))
                .andExpect(jsonPath("$.detail").value("Le service client est indisponible, réessayez plus tard"));
    }
}
