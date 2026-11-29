package com.isp.customer.web;

import com.isp.customer.domain.Customer;
import com.isp.customer.domain.CustomerType;
import com.isp.customer.domain.PriceLevel;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    public record CustomerRequest(@NotNull CustomerType type,
                                  @Size(max = 80) String firstName,
                                  @Size(max = 80) String lastName,
                                  @Size(max = 160) String companyName,
                                  @Email @Size(max = 160) String email,
                                  @Size(max = 40) String phone,
                                  @Size(max = 200) String addressLine,
                                  @Size(max = 80) String city,
                                  @Size(max = 80) String state,
                                  @Size(max = 20) String postalCode,
                                  @Size(max = 80) String country,
                                  @Size(max = 500) String notes,
                                  PriceLevel priceLevel) {
        public CustomerRequest(CustomerType type, String firstName, String lastName, String companyName, String email,
                               String phone, String addressLine, String city, String state, String postalCode,
                               String country, String notes) {
            this(type, firstName, lastName, companyName, email, phone, addressLine, city, state, postalCode, country,
                    notes, null);
        }

        public Customer toEntity() {
            Customer c = new Customer();
            c.setType(type);
            c.setFirstName(firstName);
            c.setLastName(lastName);
            c.setCompanyName(companyName);
            c.setEmail(email);
            c.setPhone(phone);
            c.setAddressLine(addressLine);
            c.setCity(city);
            c.setState(state);
            c.setPostalCode(postalCode);
            c.setCountry(country);
            c.setNotes(notes);
            c.setPriceLevel(priceLevel == null ? PriceLevel.RETAIL : priceLevel);
            return c;
        }
    }

    public record ActiveRequest(boolean active) { }

    public record CustomerDto(UUID id, String customerNumber, CustomerType type, String displayName, String firstName,
                              String lastName, String companyName, String email, String phone, String addressLine,
                              String city, String state, String postalCode, String country, String notes,
                              boolean active, BigDecimal totalSpent, int orderCount, Instant lastPurchaseAt,
                              Instant createdAt, PriceLevel priceLevel) {
        public static CustomerDto from(Customer c) {
            return new CustomerDto(c.getId(), c.getCustomerNumber(), c.getType(), c.displayName(), c.getFirstName(),
                    c.getLastName(), c.getCompanyName(), c.getEmail(), c.getPhone(), c.getAddressLine(), c.getCity(),
                    c.getState(), c.getPostalCode(), c.getCountry(), c.getNotes(), c.isActive(), c.getTotalSpent(),
                    c.getOrderCount(), c.getLastPurchaseAt(), c.getCreatedAt(), c.getPriceLevel());
        }
    }
}
