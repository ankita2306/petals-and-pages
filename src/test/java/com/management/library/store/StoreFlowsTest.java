package com.management.library.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.management.library.store.Domain.*;
import static com.management.library.store.Contracts.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:flows;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "store.razorpay-key=rzp_test_fixture", "store.razorpay-secret=test-fixture-only",
    "store.local-delivery-enabled=true"
})
@AutoConfigureMockMvc
@Transactional
class StoreFlowsTest {
    @Autowired StoreService store;
    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean Providers providers;
    private static final String EMAIL = "reader@example.test";
    private Product book;

    @BeforeEach void setup() {
        store.register(new Register("Reader", EMAIL, "a-long-test-password"));
        book = store.catalogue(false).stream().filter(p -> p.kind == Kind.BOOK).findFirst().orElseThrow();
        when(providers.createPaymentOrder(any())).thenAnswer(call -> "order_" + UUID.randomUUID().toString().replace("-", ""));
        when(providers.serviceable(anyString())).thenReturn(true);
    }
    private Checkout checkout(List<CartLine> items) {
        return new Checkout(UUID.randomUUID().toString(), items, Fulfilment.PICKUP, "+919876543210", "", "", "", "", "");
    }
    private CartLine buy(int quantity) { return new CartLine(book.id, Mode.BUY, quantity, 0); }
    private OrderView paidRental() {
        OrderView order = store.checkout(EMAIL, checkout(List.of(new CartLine(book.id, Mode.RENT, 1, 7))));
        return store.verifyPayment(EMAIL, order.id(), new VerifyPayment("pay_fixture", order.providerOrderId(), "0".repeat(64)));
    }
    @Test void serverPricesAndCheckoutIdempotencyReserveOnce() {
        int before = book.stock;
        Checkout request = checkout(List.of(buy(2)));
        OrderView first = store.checkout(EMAIL, request), retry = store.checkout(EMAIL, request);
        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(first.totalPaise()).isEqualTo(book.pricePaise * 2);
        assertThat(book.stock).isEqualTo(before - 2);
        verify(providers, times(1)).createPaymentOrder(any());
    }
    @Test void insufficientInventoryDoesNotCreatePaymentOrder() {
        book.stock = 1;
        assertThatThrownBy(() -> store.checkout(EMAIL, checkout(List.of(buy(2)))))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Not enough stock");
        verify(providers, never()).createPaymentOrder(any());
    }
    @Test void invalidRentalPeriodRejected() {
        assertThatThrownBy(() -> store.checkout(EMAIL, checkout(List.of(new CartLine(book.id, Mode.RENT, 1, 2)))))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("7, 14 or 30");
    }
    @Test void cancelledReservationRestoresStockOnlyOnce() {
        int before = book.stock;
        OrderView order = store.checkout(EMAIL, checkout(List.of(buy(1))));
        store.cancelOrder(EMAIL, order.id()); store.cancelOrder(EMAIL, order.id());
        assertThat(book.stock).isEqualTo(before);
    }
    @Test void latePaymentNeedsReviewAndDoesNotConsumeReleasedStock() {
        int before = book.stock;
        OrderView order = store.checkout(EMAIL, checkout(List.of(buy(1))));
        store.cancelOrder(EMAIL, order.id());
        OrderView paid = store.verifyPayment(EMAIL, order.id(), new VerifyPayment("pay_late", order.providerOrderId(), "0".repeat(64)));
        assertThat(paid.state()).isEqualTo(State.PAYMENT_REVIEW);
        assertThat(book.stock).isEqualTo(before);
    }
    @Test void capturedPaymentReplaysDoNotRegressFulfilment() {
        OrderView order = paidRental();
        store.transition(order.id(), State.PACKING);
        store.webhookPayment(order.providerOrderId(), order.paymentId());
        assertThat(store.orderView(order.id()).state()).isEqualTo(State.PACKING);
    }
    @Test void rentalStartsAtCollectionAndReturnIsIdempotent() {
        int before = book.rentalStock;
        OrderView order = paidRental();
        assertThat(order.depositPaise()).isEqualTo(50000);
        assertThat(order.items().getFirst().dueDate).isNull();
        store.transition(order.id(), State.PACKING);
        store.transition(order.id(), State.READY);
        OrderView collected = store.transition(order.id(), State.COMPLETED);
        assertThat(collected.items().getFirst().dueDate).isEqualTo(LocalDate.now(StoreService.STORE_ZONE).plusDays(7));
        store.returnRentals(order.id()); store.returnRentals(order.id());
        assertThat(book.rentalStock).isEqualTo(before);
    }
    @Test void pendingOrderCannotBeMarkedPaidByAdmin() {
        OrderView order = store.checkout(EMAIL, checkout(List.of(buy(1))));
        assertThatThrownBy(() -> store.transition(order.id(), State.PAID))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("cannot be marked paid");
    }
    @Test void flowersNeverGoThroughNationalCourier() {
        Product flower = store.catalogue(false).stream().filter(p -> p.kind == Kind.BOUQUET).findFirst().orElseThrow();
        Checkout request = new Checkout(UUID.randomUUID().toString(), List.of(new CartLine(flower.id, Mode.BUY, 1, 0)),
            Fulfilment.DELIVERY, "+919876543210", "12 Example Road", "Gurugram", "Haryana", "122003", "");
        assertThat(store.checkout(EMAIL, request).deliveryKind()).isEqualTo("LOCAL");
        verify(providers, never()).serviceable(anyString());
    }
    @Test void seatCapacityAndDuplicateBookingAreEnforced() {
        LocalDate day = LocalDate.now(StoreService.STORE_ZONE).plusDays(1);
        SeatRequest request = new SeatRequest(day, 11, 4);
        BookingView booking = store.book(EMAIL, request);
        assertThat(store.slots(day).stream().filter(s -> s.hour() == 11).findFirst().orElseThrow().available()).isEqualTo(8);
        assertThatThrownBy(() -> store.book(EMAIL, request)).isInstanceOf(ResponseStatusException.class);
        store.cancelBooking(EMAIL, booking.id()); store.cancelBooking(EMAIL, booking.id());
        assertThat(store.slots(day).stream().filter(s -> s.hour() == 11).findFirst().orElseThrow().available()).isEqualTo(12);
    }
    @Test void customerCannotAccessAnotherCustomersOrder() {
        OrderView order = store.checkout(EMAIL, checkout(List.of(buy(1))));
        store.register(new Register("Other", "other@example.test", "another-long-password"));
        assertThatThrownBy(() -> store.cancelOrder("other@example.test", order.id()))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
    }
    @Test void routesRequireLoginAdminAndCsrf() throws Exception {
        mvc.perform(get("/api/catalogue")).andExpect(status().isOk());
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/products").with(user(EMAIL))).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders").with(user(EMAIL)).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(checkout(List.of(buy(1)))))).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders").with(user(EMAIL)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(checkout(List.of(buy(1)))))).andExpect(status().isCreated());
    }
    @Test void passwordsAreHashedAndNeverReturned() throws Exception {
        assertThat(store.customer(EMAIL).password).startsWith("$2");
        mvc.perform(get("/api/session").with(user(EMAIL))).andExpect(status().isOk())
            .andExpect(jsonPath("$.user.email").value(EMAIL)).andExpect(jsonPath("$.user.password").doesNotExist());
    }
}
