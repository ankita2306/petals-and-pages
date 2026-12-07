package com.management.library.store;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.management.library.store.Contracts.*;
import static com.management.library.store.Domain.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:concurrency;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "store.razorpay-key=rzp_test_fixture", "store.razorpay-secret=test-fixture-only"
})
class ConcurrentReservationsTest {
    @Autowired StoreService store;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @MockitoBean Providers providers;

    @Test void simultaneousBuyersCannotOversellTheLastCopy() throws Exception {
        List<String> readers = readers(2);
        Long productId = tx.execute(status -> {
            Product product = em.createQuery("from Product where kind = :kind", Product.class)
                .setParameter("kind", Kind.BOOK).setMaxResults(1).getSingleResult();
            product.stock = 1; return product.id;
        });
        when(providers.createPaymentOrder(any())).thenAnswer(call -> "order_" + UUID.randomUUID().toString().replace("-", ""));
        int successful = race(readers, email -> store.checkout(email,
            new Checkout(UUID.randomUUID().toString(), List.of(new CartLine(productId, Mode.BUY, 1, 0)),
                Fulfilment.PICKUP, "+919876543210", "", "", "", "", "")));
        assertThat(successful).isEqualTo(1);
        assertThat(store.catalogue(false).stream().filter(p -> p.id.equals(productId)).findFirst().orElseThrow().stock).isZero();
    }

    @Test void simultaneousBookingsNeverExceedTwelveSeats() throws Exception {
        LocalDate day = LocalDate.now(StoreService.STORE_ZONE).plusDays(2);
        int successful = race(readers(4), email -> store.book(email, new SeatRequest(day, 13, 4)));
        assertThat(successful).isEqualTo(3);
        assertThat(store.slots(day).stream().filter(s -> s.hour() == 13).findFirst().orElseThrow().available()).isZero();
    }
    private List<String> readers(int count) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String email = UUID.randomUUID() + "@example.test";
            store.register(new Register("Reader", email, "concurrent-test-password"));
            result.add(email);
        }
        return result;
    }
    private int race(List<String> users, java.util.function.Consumer<String> action) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(users.size())) {
            List<Future<Integer>> results = users.stream().map(email -> pool.submit(() -> {
                start.await();
                try { action.accept(email); return 1; }
                catch (ResponseStatusException error) {
                    if (error.getStatusCode().value() != 409) throw error;
                    return 0;
                }
            })).toList();
            start.countDown();
            int successful = 0;
            for (Future<Integer> result : results) successful += result.get(20, TimeUnit.SECONDS);
            return successful;
        }
    }
}
