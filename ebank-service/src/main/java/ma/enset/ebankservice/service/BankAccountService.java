package ma.enset.ebankservice.service;


import lombok.RequiredArgsConstructor;
import ma.enset.ebankservice.client.CustomerRestClient;
import ma.enset.ebankservice.entity.BankAccount;
import ma.enset.ebankservice.exception.BankAccountNotFoundException;
import ma.enset.ebankservice.model.Customer;
import ma.enset.ebankservice.repository.BankAccountRepository;
import org.springframework.stereotype.Service;

import java.util.List;


@Service
@RequiredArgsConstructor
public class BankAccountService {

    private final BankAccountRepository bankAccountRepository;
    private final CustomerRestClient customerRestClient;

    private BankAccount withCustomer(BankAccount account) {
        Customer customer = customerRestClient.findCustomerById(account.getCustomerId());
        account.setCustomer(customer);
        return account;
    }

    public List<BankAccount> getAllAccounts() {
        List<BankAccount> accounts = bankAccountRepository.findAll();
        accounts.forEach(this::withCustomer);
        return accounts;
    }

    public BankAccount getAccountById(String id) {
        BankAccount account = bankAccountRepository.findById(id)
                .orElseThrow(() -> new BankAccountNotFoundException(id));
        return withCustomer(account);
    }


}
