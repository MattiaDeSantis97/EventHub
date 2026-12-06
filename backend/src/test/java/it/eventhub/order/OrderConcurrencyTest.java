package it.eventhub.order;

import it.eventhub.auth.UserService;
import it.eventhub.domain.Role;
import it.eventhub.order.OrderDtos.OrderItem;
import it.eventhub.order.OrderDtos.OrderRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * NOT @Transactional: every purchase must commit for real, like two people buying at the same moment.
 * Data is created with plain SQL and deleted in @AfterEach.
 */
@SpringBootTest
class OrderConcurrencyTest {

    static final String EMAIL = "race@eventhub.it";
    static final int TICKETS = 3;
    static final int BUYERS = 10;

    @Autowired OrderService orderService;
    @Autowired UserService userService;
    @Autowired JdbcTemplate jdbc;

    long venueId;
    long categoryId;
    long eventId;
    long ticketTypeId;

    @BeforeEach
    void setUp() {
        userService.createIfAbsent(EMAIL, "secret123", "Race", "Test", Set.of(Role.Name.ORGANIZER));
        long userId = jdbc.queryForObject("select id from users where email = ?", Long.class, EMAIL);
        venueId = jdbc.queryForObject("insert into venues (name, address, city, country) "
                + "values ('V', 'Via 1', 'Roma', 'Italia') returning id", Long.class);
        categoryId = jdbc.queryForObject("insert into categories (name) values (?) returning id",
                Long.class, "Race-" + System.nanoTime());
        eventId = jdbc.queryForObject("insert into events (dtype, title, start_at, end_at, status, base_price, "
                + "venue_id, category_id, organizer_id) values ('CONCERT', 'Race', now() + interval '10 days', "
                + "now() + interval '11 days', 'PUBLISHED', 10, ?, ?, ?) returning id",
                Long.class, venueId, categoryId, userId);
        jdbc.update("insert into concerts (event_id, artist) values (?, 'Band')", eventId);
        ticketTypeId = jdbc.queryForObject("insert into ticket_types (event_id, name, price, quantity_total) "
                + "values (?, 'Last ones', 10, ?) returning id", Long.class, eventId, TICKETS);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from orders where user_id = (select id from users where email = ?)", EMAIL); // tickets cascade
        jdbc.update("delete from events where id = ?", eventId); // concerts and ticket types cascade
        jdbc.update("delete from categories where id = ?", categoryId);
        jdbc.update("delete from venues where id = ?", venueId);
        jdbc.update("delete from users where email = ?", EMAIL);
    }

    @Test
    void manyBuyersAtOnceNeverOversell() throws Exception {
        OrderRequest oneTicket = new OrderRequest(List.of(new OrderItem(ticketTypeId, 1)), null);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(BUYERS);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < BUYERS; i++) {
            Callable<Boolean> buy = () -> {
                start.await(); // all threads start together
                try {
                    orderService.create(oneTicket, EMAIL);
                    return true;
                } catch (ResponseStatusException e) { // 409 sold out
                    return false;
                }
            };
            results.add(pool.submit(buy));
        }
        start.countDown();
        int ok = 0;
        for (Future<Boolean> r : results) {
            ok += r.get() ? 1 : 0;
        }
        pool.shutdown();

        assertThat(ok).isEqualTo(TICKETS);
        assertThat(jdbc.queryForObject("select quantity_sold from ticket_types where id = ?", Integer.class, ticketTypeId))
                .isEqualTo(TICKETS);
        assertThat(jdbc.queryForObject("select count(*) from tickets where ticket_type_id = ?", Integer.class, ticketTypeId))
                .isEqualTo(TICKETS);
    }
}
