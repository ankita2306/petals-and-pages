package com.management.library.store;

import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

public final class Domain {
    private Domain() {}
    public enum Kind { BOOK, FLOWER, BOUQUET }
    public enum Mode { BUY, RENT }
    public enum Fulfilment { PICKUP, DELIVERY }
    public enum State { PENDING_PAYMENT, PAID, PACKING, READY, SHIPPED, COMPLETED, CANCELLED, PAYMENT_REVIEW, REFUNDED }

    @Entity(name = "Customer") @Table(name = "customers") @NoArgsConstructor
    public static class Customer {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
        @Column(nullable = false, unique = true) String email;
        @Column(nullable = false) String password;
        @Column(nullable = false) String name;
        @Column(nullable = false) String role = "CUSTOMER";
    }

    @Entity(name = "Product") @Table(name = "products") @NoArgsConstructor
    public static class Product {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        @Version public long version;
        @Column(nullable = false) public String title;
        public String author;
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) @Column(nullable = false) public Kind kind;
        @Column(nullable = false) public String genre;
        @Column(length = 1500, nullable = false) public String description;
        public long pricePaise;
        public long rentalDailyPaise;
        public int stock;
        public int rentalStock;
        public boolean active = true;
        public String colour;
    }

    @Entity(name = "ShopOrder") @Table(name = "shop_orders") @NoArgsConstructor
    public static class ShopOrder {
        @Id String id;
        @Column(nullable = false) Long customerId;
        @Column(nullable = false) String checkoutKey;
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) @Column(nullable = false) State state = State.PENDING_PAYMENT;
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) @Column(nullable = false) Fulfilment fulfilment;
        String deliveryKind;
        String customerName;
        String email;
        String phone;
        String address;
        String city;
        String region;
        String pincode;
        @Column(length = 500) String giftMessage;
        long totalPaise;
        long shippingPaise;
        long depositPaise;
        Instant createdAt;
        Instant expiresAt;
        @Column(unique = true) String providerOrderId;
        @Column(unique = true) String paymentId;
        String shipmentId;
        String shippingStatus = "NOT_REQUESTED";
        String emailStatus = "NOT_SENT";
        String smsStatus = "NOT_SENT";
        boolean rentalsReturned;
        String depositRefundId;
        @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
        @JoinColumn(name = "order_id", nullable = false)
        @OrderBy("productId ASC")
        List<OrderLine> items = new ArrayList<>();
    }

    @Entity(name = "OrderLine") @Table(name = "order_lines") @NoArgsConstructor
    public static class OrderLine {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
        public Long productId;
        public String title;
        @Enumerated(EnumType.STRING) @JdbcTypeCode(SqlTypes.VARCHAR) public Mode mode;
        public int quantity;
        public int rentalDays;
        public long unitPaise;
        public LocalDate dueDate;
    }

    @Entity(name = "ReadingSlot") @Table(name = "reading_slots") @NoArgsConstructor
    public static class ReadingSlot {
        @Id String id;
        @Column(name = "slot_day") LocalDate day;
        @Column(name = "slot_hour") int hour;
        int reserved;
    }

    @Entity(name = "Booking") @Table(name = "bookings") @NoArgsConstructor
    public static class Booking {
        @Id String id;
        Long customerId;
        String customerName;
        String slotId;
        @Column(name = "slot_day") LocalDate day;
        @Column(name = "slot_hour") int hour;
        int seats;
        boolean cancelled;
    }
}
