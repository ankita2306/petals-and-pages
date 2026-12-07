package com.management.library.store;

import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.management.library.store.Domain.*;
import static com.management.library.store.Contracts.*;

@Service
@Transactional
public class StoreService {
    static final ZoneId STORE_ZONE = ZoneId.of("Asia/Kolkata");
    private final EntityManager em;
    private final PasswordEncoder passwords;
    private final StoreConfig.Settings settings;
    private final Providers providers;

    public StoreService(EntityManager em, PasswordEncoder passwords, StoreConfig.Settings settings, Providers providers) {
        this.em = em; this.passwords = passwords; this.settings = settings; this.providers = providers;
    }
    static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
    static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found."); }

    public void register(Register input) {
        String email = input.email().strip().toLowerCase(Locale.ROOT);
        if (input.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw bad("Password must be at most 72 UTF-8 bytes.");
        }
        if (!em.createQuery("from Customer where email = :email", Customer.class).setParameter("email", email).getResultList().isEmpty()) {
            throw conflict("Registration could not be completed. Try signing in instead.");
        }
        Customer user = new Customer();
        user.name = input.name().strip(); user.email = email; user.password = passwords.encode(input.password());
        em.persist(user);
    }
    Customer customer(String email) {
        return em.createQuery("from Customer where email = :email", Customer.class)
            .setParameter("email", email).getResultStream().findFirst().orElseThrow(StoreService::missing);
    }
    @Transactional(readOnly = true)
    public Map<String, Object> profile(String email) {
        Customer user = customer(email);
        return Map.of("name", user.name, "email", user.email, "admin", user.role.equals("ADMIN"));
    }
    @Transactional(readOnly = true)
    public List<Product> catalogue(boolean admin) {
        return em.createQuery("from Product" + (admin ? "" : " where active = true") + " order by id", Product.class).getResultList();
    }
    public Product saveProduct(Long id, ProductInput input) {
        if (input.kind() != Kind.BOOK && (input.rentalDailyPaise() != 0 || input.rentalStock() != 0)) {
            throw bad("Only books can have rental pricing or rental inventory.");
        }
        if (input.rentalStock() > 0 && input.rentalDailyPaise() == 0) throw bad("Set a daily price before offering rentals.");
        Product product = id == null ? new Product() : em.find(Product.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (product == null) throw missing();
        if (id != null && product.version != input.version()) throw conflict("Inventory changed. Reload the product before saving.");
        product.title = input.title().strip(); product.author = input.author(); product.kind = input.kind();
        product.genre = input.genre().strip(); product.description = input.description().strip();
        product.pricePaise = input.pricePaise(); product.rentalDailyPaise = input.rentalDailyPaise();
        product.stock = input.stock(); product.rentalStock = input.rentalStock();
        product.active = input.active(); product.colour = input.colour();
        if (id == null) em.persist(product);
        return product;
    }
    public OrderView checkout(String email, Checkout request) {
        Customer user = customer(email);
        em.lock(user, LockModeType.PESSIMISTIC_WRITE);
        var existing = em.createQuery("from ShopOrder where customerId = :user and checkoutKey = :key", ShopOrder.class)
            .setParameter("user", user.id).setParameter("key", request.checkoutKey()).getResultList();
        if (!existing.isEmpty()) return view(existing.getFirst());
        if (!settings.payments()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "Online checkout is not enabled yet. No money has been taken.");
        long pending = em.createQuery("select count(o) from ShopOrder o where customerId = :user and state = :state", Long.class)
            .setParameter("user", user.id).setParameter("state", State.PENDING_PAYMENT).getSingleResult();
        if (pending >= 3) throw conflict("Finish or cancel your existing unpaid orders before creating another.");
        if (request.fulfilment() == Fulfilment.DELIVERY) {
            if (blank(request.address()) || blank(request.city()) || blank(request.region()) || blank(request.pincode())) {
                throw bad("A complete delivery address and six-digit pincode are required.");
            }
        }
        ShopOrder order = new ShopOrder();
        order.id = UUID.randomUUID().toString(); order.customerId = user.id;
        order.checkoutKey = request.checkoutKey(); order.fulfilment = request.fulfilment();
        order.deliveryKind = request.fulfilment() == Fulfilment.PICKUP ? "PICKUP" : "COURIER";
        order.customerName = user.name; order.email = user.email; order.phone = request.phone();
        order.address = request.address(); order.city = request.city(); order.region = request.region();
        order.pincode = request.pincode(); order.giftMessage = request.giftMessage();
        order.createdAt = Instant.now(); order.expiresAt = order.createdAt.plus(Duration.ofMinutes(15));
        Set<String> unique = new HashSet<>();
        for (CartLine cart : request.items().stream().sorted(Comparator.comparing(CartLine::productId)).toList()) {
            if (!unique.add(cart.productId() + ":" + cart.mode())) throw bad("Combine duplicate cart entries.");
            Product product = em.find(Product.class, cart.productId(), LockModeType.PESSIMISTIC_WRITE);
            if (product == null || !product.active) throw conflict("An item is no longer available.");
            if (product.kind != Kind.BOOK && request.fulfilment() == Fulfilment.DELIVERY) {
                // Perishable flowers are intentionally limited to the configured local service area.
                if (!Arrays.asList(settings.text("flower-pincodes").split(",")).contains(request.pincode())) {
                    throw bad("Flowers and bouquets are local to Gurugram. Choose pickup or remove them for pan-India book delivery.");
                }
                if (!Boolean.parseBoolean(settings.text("local-delivery-enabled"))) {
                    throw bad("Local flower delivery is not enabled yet. Choose store pickup.");
                }
                order.deliveryKind = "LOCAL";
            }
            OrderLine line = new OrderLine();
            line.productId = product.id; line.title = product.title; line.mode = cart.mode(); line.quantity = cart.quantity();
            if (cart.mode() == Mode.RENT) {
                if (product.kind != Kind.BOOK || product.rentalDailyPaise <= 0 ||
                    !Set.of(7, 14, 30).contains(cart.rentalDays())) throw bad("Rent eligible books for 7, 14 or 30 days.");
                if (request.fulfilment() != Fulfilment.PICKUP) throw bad("Rentals are collected and returned at the Gurugram store.");
                if (product.rentalStock < cart.quantity()) throw conflict("Not enough rental copies of " + product.title + ".");
                product.rentalStock -= cart.quantity();
                line.rentalDays = cart.rentalDays(); line.unitPaise = product.rentalDailyPaise * cart.rentalDays();
                order.depositPaise += settings.number("rental-deposit-paise") * cart.quantity();
            } else {
                if (product.stock < cart.quantity()) throw conflict("Not enough stock of " + product.title + ".");
                product.stock -= cart.quantity(); line.unitPaise = product.pricePaise;
            }
            order.items.add(line); order.totalPaise += line.unitPaise * line.quantity;
        }
        if (order.deliveryKind.equals("COURIER") && !providers.serviceable(request.pincode())) {
            throw bad("No delivery partner is currently available for this pincode.");
        }
        order.shippingPaise = request.fulfilment() == Fulfilment.DELIVERY ? settings.number("shipping-paise") : 0;
        order.totalPaise += order.shippingPaise + order.depositPaise;
        if (order.totalPaise > 5000000) throw bad("For orders above INR 50,000, please contact the store.");
        order.providerOrderId = providers.createPaymentOrder(order);
        em.persist(order);
        return view(order);
    }
    private boolean blank(String text) { return text == null || text.isBlank(); }
    ShopOrder lockedOrder(String id) {
        ShopOrder order = em.find(ShopOrder.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (order == null) throw missing();
        return order;
    }
    private ShopOrder ownedOrder(String email, String id) {
        ShopOrder order = lockedOrder(id);
        if (!order.customerId.equals(customer(email).id)) throw missing();
        return order;
    }
    public OrderView verifyPayment(String email, String id, VerifyPayment request) {
        ShopOrder order = ownedOrder(email, id);
        if (!request.providerOrderId().equals(order.providerOrderId)) throw bad("Payment belongs to a different order.");
        providers.verifyCheckout(request.providerOrderId(), request.paymentId(), request.signature());
        acceptPayment(order, request.paymentId());
        return view(order);
    }
    public String webhookPayment(String providerOrderId, String paymentId) {
        var orders = em.createQuery("from ShopOrder where providerOrderId = :provider", ShopOrder.class)
            .setParameter("provider", providerOrderId).getResultList();
        if (orders.isEmpty()) throw missing();
        ShopOrder order = lockedOrder(orders.getFirst().id);
        acceptPayment(order, paymentId);
        return order.id;
    }
    private void acceptPayment(ShopOrder order, String paymentId) {
        if (paymentId.equals(order.paymentId)) return;
        if (order.paymentId != null) throw conflict("Another payment is already recorded; contact the store.");
        providers.verifyCaptured(order, paymentId);
        order.paymentId = paymentId;
        if (order.state == State.PENDING_PAYMENT && Instant.now().isBefore(order.expiresAt)) {
            order.state = State.PAID;
        } else {
            if (order.state == State.PENDING_PAYMENT) releaseStock(order);
            order.state = State.PAYMENT_REVIEW;
        }
    }
    @Transactional(readOnly = true)
    public List<OrderView> orders(String email, boolean admin) {
        var query = em.createQuery("from ShopOrder" + (admin ? "" : " where customerId = :customer") + " order by createdAt desc", ShopOrder.class);
        if (!admin) query.setParameter("customer", customer(email).id);
        return query.setMaxResults(200).getResultList().stream().map(this::view).toList();
    }
    public void cancelOrder(String email, String id) {
        ShopOrder order = ownedOrder(email, id);
        if (order.state == State.CANCELLED) return;
        if (order.state != State.PENDING_PAYMENT) throw conflict("Paid orders require store-assisted cancellation and refund.");
        releaseStock(order); order.state = State.CANCELLED;
    }
    @Transactional(readOnly = true)
    public List<String> expiredOrders() {
        return em.createQuery("select id from ShopOrder where state = :state and expiresAt < :now", String.class)
            .setParameter("state", State.PENDING_PAYMENT).setParameter("now", Instant.now()).getResultList();
    }
    public void expire(String id) {
        ShopOrder order = lockedOrder(id);
        if (order.state == State.PENDING_PAYMENT && Instant.now().isAfter(order.expiresAt)) {
            releaseStock(order); order.state = State.CANCELLED;
        }
    }
    private void releaseStock(ShopOrder order) {
        for (OrderLine line : order.items.stream().sorted(Comparator.comparing(l -> l.productId)).toList()) {
            Product product = em.find(Product.class, line.productId, LockModeType.PESSIMISTIC_WRITE);
            if (line.mode == Mode.RENT) product.rentalStock += line.quantity;
            else product.stock += line.quantity;
        }
    }
    public OrderView transition(String id, State next) {
        ShopOrder order = lockedOrder(id);
        boolean valid = switch (order.state) {
            case PAID -> next == State.PACKING;
            case PACKING -> order.fulfilment == Fulfilment.PICKUP ? next == State.READY :
                next == State.SHIPPED && order.shipmentId != null;
            case READY -> next == State.COMPLETED;
            case SHIPPED -> next == State.COMPLETED;
            default -> false;
        };
        if (!valid) throw conflict("Invalid order transition. Payments cannot be marked paid manually.");
        order.state = next;
        if (next == State.COMPLETED) {
            for (OrderLine line : order.items) {
                if (line.mode == Mode.RENT && line.dueDate == null) {
                    line.dueDate = LocalDate.now(STORE_ZONE).plusDays(line.rentalDays);
                }
            }
        }
        return view(order);
    }
    public OrderView returnRentals(String id) {
        ShopOrder order = lockedOrder(id);
        if (order.state != State.COMPLETED || order.depositPaise == 0) throw conflict("Only collected rentals can be returned.");
        if (!order.rentalsReturned) {
            for (OrderLine line : order.items) if (line.mode == Mode.RENT) {
                Product product = em.find(Product.class, line.productId, LockModeType.PESSIMISTIC_WRITE);
                product.rentalStock += line.quantity;
            }
            order.rentalsReturned = true;
        }
        return view(order);
    }
    public OrderView dispatchLocal(String id) {
        ShopOrder order = lockedOrder(id);
        if (!"LOCAL".equals(order.deliveryKind) || order.state != State.PACKING) {
            throw conflict("Only a packed local-delivery order can be handed to the store runner.");
        }
        order.shippingStatus = "LOCAL_DISPATCHED";
        order.state = State.SHIPPED;
        return view(order);
    }
    @Transactional(readOnly = true)
    public OrderView orderView(String id) { return view(Optional.ofNullable(em.find(ShopOrder.class, id)).orElseThrow(StoreService::missing)); }
    OrderView view(ShopOrder order) {
        return new OrderView(order.id, order.state, order.fulfilment, order.deliveryKind, order.totalPaise, order.shippingPaise,
            order.depositPaise, order.createdAt, order.expiresAt, order.providerOrderId, order.paymentId,
            order.customerName, order.email, order.phone, order.address, order.city, order.region, order.pincode,
            order.giftMessage, order.shipmentId, order.shippingStatus, order.emailStatus, order.smsStatus,
            order.rentalsReturned, order.depositRefundId, List.copyOf(order.items));
    }
    public void prepareSlots() {
        LocalDate today = LocalDate.now(STORE_ZONE);
        for (int day = 0; day < 31; day++) for (int hour = 10; hour < 20; hour++) {
            String id = today.plusDays(day) + "-" + hour;
            if (em.find(ReadingSlot.class, id) == null) {
                ReadingSlot slot = new ReadingSlot(); slot.id = id; slot.day = today.plusDays(day); slot.hour = hour;
                em.persist(slot);
            }
        }
    }
    @Transactional(readOnly = true)
    public List<SlotView> slots(LocalDate day) {
        validateDay(day);
        return em.createQuery("from ReadingSlot where day = :day order by hour", ReadingSlot.class)
            .setParameter("day", day).getResultList().stream()
            .filter(slot -> future(slot.day, slot.hour))
            .map(slot -> new SlotView(slot.day, slot.hour, 12 - slot.reserved)).toList();
    }
    public BookingView book(String email, SeatRequest request) {
        validateDay(request.day());
        if (!future(request.day(), request.hour())) throw bad("Choose a future reading slot.");
        Customer user = customer(email);
        em.lock(user, LockModeType.PESSIMISTIC_WRITE);
        ReadingSlot slot = em.find(ReadingSlot.class, request.day() + "-" + request.hour(), LockModeType.PESSIMISTIC_WRITE);
        if (slot == null) throw missing();
        long count = em.createQuery("select count(b) from Booking b where customerId = :user and slotId = :slot and cancelled = false", Long.class)
            .setParameter("user", user.id).setParameter("slot", slot.id).getSingleResult();
        if (count > 0) throw conflict("You already have a booking for this slot.");
        if (slot.reserved + request.seats() > 12) throw conflict("Not enough seats left. Choose another slot.");
        slot.reserved += request.seats();
        Booking booking = new Booking(); booking.id = UUID.randomUUID().toString(); booking.customerId = user.id;
        booking.customerName = user.name; booking.slotId = slot.id; booking.day = slot.day;
        booking.hour = slot.hour; booking.seats = request.seats();
        em.persist(booking); return bookingView(booking);
    }
    public void cancelBooking(String email, String id) {
        Booking booking = em.find(Booking.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (booking == null || !booking.customerId.equals(customer(email).id)) throw missing();
        if (booking.cancelled) return;
        if (!future(booking.day, booking.hour)) throw conflict("This reading slot has already started.");
        ReadingSlot slot = em.find(ReadingSlot.class, booking.slotId, LockModeType.PESSIMISTIC_WRITE);
        slot.reserved -= booking.seats; booking.cancelled = true;
    }
    @Transactional(readOnly = true)
    public List<BookingView> bookings(String email, boolean admin) {
        var query = em.createQuery("from Booking" + (admin ? "" : " where customerId = :user") + " order by day desc, hour desc", Booking.class);
        if (!admin) query.setParameter("user", customer(email).id);
        return query.setMaxResults(200).getResultList().stream().map(this::bookingView).toList();
    }
    private BookingView bookingView(Booking b) { return new BookingView(b.id, b.customerName, b.day, b.hour, b.seats, b.cancelled); }
    private boolean future(LocalDate day, int hour) { return day.atTime(hour, 0).atZone(STORE_ZONE).isAfter(ZonedDateTime.now(STORE_ZONE)); }
    private void validateDay(LocalDate day) {
        LocalDate today = LocalDate.now(STORE_ZONE);
        if (day.isBefore(today) || day.isAfter(today.plusDays(30))) throw bad("Book a reading slot within the next 30 days.");
    }
}
