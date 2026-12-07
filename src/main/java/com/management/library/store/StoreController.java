package com.management.library.store;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import static com.management.library.store.Contracts.*;

@RestController
@RequestMapping("/api")
public class StoreController {
    private final StoreService store;
    private final IntegrationService integrations;
    private final Providers providers;
    private final StoreConfig.Settings settings;
    private final ObjectMapper json;
    private final EntityManager em;
    public StoreController(StoreService store, IntegrationService integrations, Providers providers,
                           StoreConfig.Settings settings, ObjectMapper json, EntityManager em) {
        this.store = store; this.integrations = integrations; this.providers = providers;
        this.settings = settings; this.json = json; this.em = em;
    }
    @GetMapping("/health") public Map<String, String> health() {
        em.createNativeQuery("SELECT 1").getSingleResult();
        return Map.of("status", "UP");
    }
    @GetMapping("/session") public Map<String, Object> session(Principal principal, CsrfToken csrf) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("csrfToken", csrf.getToken()); result.put("csrfHeader", csrf.getHeaderName());
        result.put("user", principal == null ? null : store.profile(principal.getName()));
        return result;
    }
    @GetMapping("/config") public Map<String, Object> config() {
        return Map.of("name", settings.text("name"), "address", settings.text("address"),
            "paymentsEnabled", settings.payments(), "paymentKey", settings.text("razorpay-key"),
            "deliveryEnabled", settings.shipping(), "shippingPaise", settings.number("shipping-paise"),
            "rentalDepositPaise", settings.number("rental-deposit-paise"),
            "demo", Boolean.parseBoolean(settings.text("demo")),
            "localDeliveryEnabled", Boolean.parseBoolean(settings.text("local-delivery-enabled")));
    }
    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public void register(@Valid @RequestBody Register input) { store.register(input); }
    @GetMapping("/catalogue") public List<Domain.Product> catalogue() { return store.catalogue(false); }
    @PostMapping("/orders") @ResponseStatus(HttpStatus.CREATED)
    public OrderView checkout(Principal principal, @Valid @RequestBody Checkout input) {
        return store.checkout(principal.getName(), input);
    }
    @GetMapping("/orders") public List<OrderView> orders(Principal principal) { return store.orders(principal.getName(), false); }
    @PostMapping("/orders/{id}/cancel") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelOrder(Principal principal, @PathVariable String id) { store.cancelOrder(principal.getName(), id); }
    @PostMapping("/orders/{id}/payment")
    public OrderView verify(Principal principal, @PathVariable String id, @Valid @RequestBody VerifyPayment input) {
        OrderView order = store.verifyPayment(principal.getName(), id, input);
        integrations.notifyPaid(id);
        return order;
    }
    @PostMapping("/payments/webhook")
    public Map<String, Boolean> webhook(@RequestBody String body,
                                        @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature)
            throws JsonProcessingException {
        if (body.length() > 100000) throw StoreService.bad("Webhook is too large.");
        providers.verifyWebhook(body, signature);
        JsonNode event = json.readTree(body);
        if ("payment.captured".equals(event.path("event").asText())) {
            JsonNode payment = event.path("payload").path("payment").path("entity");
            String id = store.webhookPayment(payment.path("order_id").asText(), payment.path("id").asText());
            integrations.notifyPaid(id);
        }
        return Map.of("received", true);
    }
    @GetMapping("/slots") public List<SlotView> slots(@RequestParam LocalDate day) { return store.slots(day); }
    @GetMapping("/bookings") public List<BookingView> bookings(Principal principal) { return store.bookings(principal.getName(), false); }
    @PostMapping("/bookings") @ResponseStatus(HttpStatus.CREATED)
    public BookingView book(Principal principal, @Valid @RequestBody SeatRequest input) { return store.book(principal.getName(), input); }
    @PostMapping("/bookings/{id}/cancel") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelBooking(Principal principal, @PathVariable String id) { store.cancelBooking(principal.getName(), id); }
    @GetMapping("/admin/products") public List<Domain.Product> inventory() { return store.catalogue(true); }
    @PostMapping("/admin/products") @ResponseStatus(HttpStatus.CREATED)
    public Domain.Product createProduct(@Valid @RequestBody ProductInput input) { return store.saveProduct(null, input); }
    @PutMapping("/admin/products/{id}")
    public Domain.Product updateProduct(@PathVariable Long id, @Valid @RequestBody ProductInput input) { return store.saveProduct(id, input); }
    @GetMapping("/admin/orders") public List<OrderView> adminOrders(Principal principal) { return store.orders(principal.getName(), true); }
    @PostMapping("/admin/orders/{id}/state")
    public OrderView state(@PathVariable String id, @Valid @RequestBody Transition input) { return store.transition(id, input.state()); }
    @PostMapping("/admin/orders/{id}/return")
    public OrderView returns(@PathVariable String id) { return store.returnRentals(id); }
    @PostMapping("/admin/orders/{id}/refund-deposit") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void refundDeposit(@PathVariable String id) { integrations.refundDeposit(id); }
    @PostMapping("/admin/orders/{id}/shipment") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void shipment(@PathVariable String id) { integrations.shipment(id); }
    @PostMapping("/admin/orders/{id}/local-dispatch")
    public OrderView dispatchLocal(@PathVariable String id) { return store.dispatchLocal(id); }
    @PostMapping("/admin/orders/{id}/notifications") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void notifications(@PathVariable String id) { integrations.notifyPaid(id); }
    @GetMapping("/admin/bookings") public List<BookingView> adminBookings(Principal principal) {
        return store.bookings(principal.getName(), true);
    }
}
