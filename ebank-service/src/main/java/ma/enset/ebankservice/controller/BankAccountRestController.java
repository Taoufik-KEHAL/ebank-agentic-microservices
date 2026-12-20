package ma.enset.ebankservice.controller;


import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import ma.enset.ebankservice.dto.CreateBankAccountRequest;
import ma.enset.ebankservice.entity.BankAccount;
import ma.enset.ebankservice.service.BankAccountService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * @author Taoufik KEHAL
 **/

@RestController
@RequestMapping("/accounts")
@RequiredArgsConstructor
public class BankAccountRestController {
    private final BankAccountService bankAccountService;

    @GetMapping
    public List<BankAccount> findAll(){
        return bankAccountService.getAllAccounts();

    }

    @GetMapping("/{id}")
    public BankAccount findById(@PathVariable String id) {

        return bankAccountService.getAccountById(id);
    }

    @PostMapping
    public ResponseEntity<BankAccount> createAccount(@Valid @RequestBody CreateBankAccountRequest request) {
        BankAccount account = bankAccountService.createAccount(request);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(account.getId())
                .toUri();

        return ResponseEntity.created(location).body(account);
    }

}
