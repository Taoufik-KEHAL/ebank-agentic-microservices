package ma.enset.ebankservice.service;

import feign.FeignException;
import ma.enset.ebankservice.client.CustomerRestClient;
import ma.enset.ebankservice.dto.CreateBankAccountRequest;
import ma.enset.ebankservice.entity.AccountType;
import ma.enset.ebankservice.entity.BankAccount;
import ma.enset.ebankservice.exception.BankAccountNotFoundException;
import ma.enset.ebankservice.exception.CustomerNotFoundException;
import ma.enset.ebankservice.exception.CustomerServiceUnavailableException;
import ma.enset.ebankservice.model.Customer;
import ma.enset.ebankservice.repository.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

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

    @Test
    void shouldCreateAccountWhenCustomerExists() {
        CreateBankAccountRequest request = new CreateBankAccountRequest(
                1L, new BigDecimal("5000.00"), "MAD", AccountType.CURRENT_ACCOUNT);
        Customer taoufik = Customer.builder().id(1L).name("Taoufik").build();

        when(customerRestClient.getCustomerById(1L)).thenReturn(taoufik);
        when(bankAccountRepository.save(any(BankAccount.class))).thenAnswer(invocation -> {
            BankAccount account = invocation.getArgument(0);
            account.setId("nouveau-compte");
            return account;
        });

        BankAccount created = bankAccountService.createAccount(request);

        ArgumentCaptor<BankAccount> captor = ArgumentCaptor.forClass(BankAccount.class);
        verify(bankAccountRepository).save(captor.capture());
        BankAccount saved = captor.getValue();

        assertThat(saved.getCustomerId()).isEqualTo(1L);
        assertThat(saved.getBalance()).isEqualByComparingTo("5000.00");
        assertThat(saved.getCurrency()).isEqualTo("MAD");
        assertThat(saved.getAccountType()).isEqualTo(AccountType.CURRENT_ACCOUNT);
        assertThat(saved.getCreatedAt()).isNotNull();

        assertThat(created.getId()).isEqualTo("nouveau-compte");
        assertThat(created.getCustomer().getName()).isEqualTo("Taoufik");
        verify(customerRestClient, times(1)).getCustomerById(1L);
    }

    @Test
    void shouldNotCreateAccountWhenCustomerDoesNotExist() {
        CreateBankAccountRequest request = new CreateBankAccountRequest(
                99L, BigDecimal.ZERO, "MAD", AccountType.SAVING_ACCOUNT);
        when(customerRestClient.getCustomerById(99L)).thenThrow(mock(FeignException.NotFound.class));

        CustomerNotFoundException exception = assertThrows(CustomerNotFoundException.class,
                () -> bankAccountService.createAccount(request));

        assertThat(exception.getCustomerId()).isEqualTo(99L);
        verify(bankAccountRepository, never()).save(any());
    }

    @Test
    void shouldNotCreateAccountWhenCustomerServiceIsUnavailable() {
        CreateBankAccountRequest request = new CreateBankAccountRequest(
                1L, BigDecimal.ZERO, "MAD", AccountType.SAVING_ACCOUNT);
        RuntimeException cause = new RuntimeException("Connection refused");
        when(customerRestClient.getCustomerById(1L)).thenThrow(cause);

        CustomerServiceUnavailableException exception = assertThrows(CustomerServiceUnavailableException.class,
                () -> bankAccountService.createAccount(request));

        assertThat(exception.getCause()).isSameAs(cause);
        verify(bankAccountRepository, never()).save(any());
    }
}
