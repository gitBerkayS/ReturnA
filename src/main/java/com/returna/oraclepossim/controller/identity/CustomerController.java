package com.returna.oraclepossim.controller.identity;

import com.returna.oraclepossim.dto.identity.CustomerActivityResponse;
import com.returna.oraclepossim.dto.identity.CustomerSummaryResponse;
import com.returna.oraclepossim.dto.identity.CustomerTransactionResponse;
import com.returna.oraclepossim.dto.identity.PageResponse;
import com.returna.oraclepossim.dto.identity.PurchaseLineResponse;
import com.returna.oraclepossim.service.identity.CustomerService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {

    private final CustomerService customers;

    public CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @GetMapping
    public PageResponse<CustomerSummaryResponse> search(@RequestParam(name = "query", required = false) String query,
                                                        @RequestParam(name = "page", required = false) Integer page,
                                                        @RequestParam(name = "size", required = false) Integer size) {
        return customers.search(query, page, size);
    }

    @GetMapping("/{customerId}")
    public CustomerSummaryResponse get(@PathVariable String customerId) {
        return customers.get(customerId);
    }

    @PostMapping
    public ResponseEntity<Void> create() {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }

    @PatchMapping("/{customerId}")
    public ResponseEntity<Void> update(@PathVariable String customerId) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }

    @GetMapping("/{customerId}/activity")
    public PageResponse<CustomerActivityResponse> activity(@PathVariable String customerId,
                                                           @RequestParam(name = "page", required = false) Integer page,
                                                           @RequestParam(name = "size", required = false) Integer size) {
        return customers.activity(customerId, page, size);
    }

    @GetMapping("/{customerId}/transactions")
    public PageResponse<CustomerTransactionResponse> transactions(@PathVariable String customerId,
                                                                  @RequestParam(name = "page", required = false) Integer page,
                                                                  @RequestParam(name = "size", required = false) Integer size) {
        return customers.transactions(customerId, page, size);
    }

    @GetMapping("/{customerId}/purchases")
    public PageResponse<PurchaseLineResponse> purchases(@PathVariable String customerId,
                                                        @RequestParam(name = "sku", required = false) String sku,
                                                        @RequestParam(name = "page", required = false) Integer page,
                                                        @RequestParam(name = "size", required = false) Integer size) {
        return customers.purchases(customerId, sku, page, size);
    }
}
