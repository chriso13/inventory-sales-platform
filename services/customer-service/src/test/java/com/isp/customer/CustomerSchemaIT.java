package com.isp.customer;

import com.isp.customer.domain.Customer;
import com.isp.customer.repo.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class CustomerSchemaIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired CustomerRepository customers;

    private Customer customer(String number, String email) {
        Customer c = new Customer();
        c.setCustomerNumber(number);
        c.setFirstName("Jane");
        c.setLastName("Doe");
        c.setEmail(email);
        return c;
    }

    @Test
    void persistsAndReadsBack() {
        Customer saved = customers.saveAndFlush(customer("C-900001", "jane@example.com"));
        assertThat(customers.findById(saved.getId())).isPresent();
        assertThat(customers.existsByEmailIgnoreCase("JANE@example.com")).isTrue();
    }

    @Test
    void emailIsUniqueIgnoringCase() {
        customers.saveAndFlush(customer("C-900002", "dup@example.com"));
        assertThatThrownBy(() -> customers.saveAndFlush(customer("C-900003", "DUP@example.com")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void severalCustomersMayHaveNoEmail() {
        customers.saveAndFlush(customer("C-900004", null));
        customers.saveAndFlush(customer("C-900005", null));
        assertThat(customers.count()).isGreaterThanOrEqualTo(2);
    }
}
