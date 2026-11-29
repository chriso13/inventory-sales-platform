package com.isp.notification.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** What this service knows about customers and sales, learned from events (it never calls those services). */
@Repository
public class ContactStore {

    public record CustomerContact(UUID customerId, String name, String email, boolean active) { }

    public record SaleCustomer(UUID saleId, UUID customerId, String saleNumber) { }

    private final JdbcTemplate jdbc;

    public ContactStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsertCustomer(UUID id, String name, String email, boolean active) {
        jdbc.update("""
                insert into customer_contacts (customer_id, name, email, active, updated_at) values (?, ?, ?, ?, now())
                on conflict (customer_id) do update set name = excluded.name, email = excluded.email,
                    active = excluded.active, updated_at = now()
                """, id, name, email, active);
    }

    public Optional<CustomerContact> customer(UUID id) {
        return jdbc.query("select customer_id, name, email, active from customer_contacts where customer_id = ?",
                (rs, i) -> new CustomerContact(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getBoolean(4)), id).stream().findFirst();
    }

    public void saveSale(UUID saleId, UUID customerId, String saleNumber) {
        jdbc.update("insert into sale_customers (sale_id, customer_id, sale_number) values (?, ?, ?) on conflict do nothing",
                saleId, customerId, saleNumber);
    }

    public Optional<SaleCustomer> sale(UUID saleId) {
        return jdbc.query("select sale_id, customer_id, sale_number from sale_customers where sale_id = ?",
                (rs, i) -> new SaleCustomer(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)),
                saleId).stream().findFirst();
    }
}
