package ma.enset.ebankservice.service;

import ma.enset.ebankservice.client.CustomerRestClient;
import ma.enset.ebankservice.entity.AccountType;
import ma.enset.ebankservice.entity.BankAccount;
import ma.enset.ebankservice.exception.BankAccountNotFoundException;
import ma.enset.ebankservice.model.Customer;
import ma.enset.ebankservice.repository.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires de BankAccountService, sans Spring, base de données ni appel réseau.
 *
 * @author Taoufik KEHAL
 */
@ExtendWith(MockitoExtension.class)
class BankAccountServiceTest {

    private static final String ACCOUNT_ID = "a1b2c3d4-0000-0000-0000-000000000001";
    private static final String UNKNOWN_ID = "inconnu-0000";

    @Mock
    private BankAccountRepository bankAccountRepository;

    @Mock
    private CustomerRestClient customerRestClient;

    @InjectMocks
    private BankAccountService bankAccountService;

    private BankAccount account;
    private Customer taoufik;
    private Customer tarik;

    @BeforeEach
    void setUp() {
        taoufik = Customer.builder().id(1L).name("Taoufik").email("taoufik@gmail.com").build();
        tarik = Customer.builder().id(2L).name("Tarik").email("tarik@gmail.com").build();

        account = BankAccount.builder()
                .id(ACCOUNT_ID)
                .createdAt(LocalDateTime.now())
                .balance(new BigDecimal("1000.00"))
                .currency("MAD")
                .accountType(AccountType.CURRENT_ACCOUNT)
                .customerId(1L)
                .build();
    }

    @Test
    void shouldReturnAllAccountsWithTheirCustomers() {
        // Given
        BankAccount savingAccount = BankAccount.builder()
                .id("a1b2c3d4-0000-0000-0000-000000000002")
                .balance(new BigDecimal("5000.00"))
                .currency("MAD")
                .accountType(AccountType.SAVING_ACCOUNT)
                .customerId(2L)
                .build();
        when(bankAccountRepository.findAll()).thenReturn(List.of(account, savingAccount));
        when(customerRestClient.findCustomerById(1L)).thenReturn(taoufik);
        when(customerRestClient.findCustomerById(2L)).thenReturn(tarik);

        // When
        List<BankAccount> accounts = bankAccountService.getAllAccounts();

        // Then
        assertThat(accounts).hasSize(2);
        assertThat(accounts)
                .extracting(BankAccount::getAccountType)
                .containsExactly(AccountType.CURRENT_ACCOUNT, AccountType.SAVING_ACCOUNT);
        assertThat(accounts)
                .extracting(a -> a.getCustomer().getName())
                .containsExactly("Taoufik", "Tarik");
        verify(bankAccountRepository).findAll();
        verify(customerRestClient).findCustomerById(1L);
        verify(customerRestClient).findCustomerById(2L);
    }

    @Test
    void shouldReturnAccountWithItsCustomerWhenIdExists() {
        // Given
        when(bankAccountRepository.findById(ACCOUNT_ID)).thenReturn(Optional.of(account));
        when(customerRestClient.findCustomerById(1L)).thenReturn(taoufik);

        // When
        BankAccount result = bankAccountService.getAccountById(ACCOUNT_ID);

        // Then
        assertThat(result.getId()).isEqualTo(ACCOUNT_ID);
        assertThat(result.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(result.getCustomerId()).isEqualTo(1L);
        assertThat(result.getCustomer()).isNotNull();
        assertThat(result.getCustomer().getName()).isEqualTo("Taoufik");
        assertThat(result.getCustomer().getEmail()).isEqualTo("taoufik@gmail.com");
    }

    @Test
    void shouldThrowExceptionWhenAccountNotFound() {
        // Given
        when(bankAccountRepository.findById(UNKNOWN_ID)).thenReturn(Optional.empty());

        // When / Then
        assertThatThrownBy(() -> bankAccountService.getAccountById(UNKNOWN_ID))
                .isInstanceOf(BankAccountNotFoundException.class)
                .hasMessage("Compte introuvable : " + UNKNOWN_ID)
                .hasFieldOrPropertyWithValue("id", UNKNOWN_ID);
        verifyNoInteractions(customerRestClient);
    }
}