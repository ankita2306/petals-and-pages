package com.management.library.store;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;
import static com.management.library.store.Domain.*;

public final class Contracts {
    private Contracts() {}
    public record Register(@NotBlank @Size(max = 80) String name,
                           @NotBlank @Email @Size(max = 200) String email,
                           @NotBlank @Size(min = 12, max = 72) String password) {}
    public record CartLine(@NotNull @Positive Long productId, @NotNull Mode mode,
                           @Min(1) @Max(10) int quantity, @Min(0) @Max(30) int rentalDays) {}
    public record Checkout(@NotBlank @Pattern(regexp = "[a-zA-Z0-9-]{16,64}") String checkoutKey,
                           @NotEmpty @Size(max = 20) List<@Valid CartLine> items,
                           @NotNull Fulfilment fulfilment,
                           @NotBlank @Pattern(regexp = "\\+91[6-9][0-9]{9}") String phone,
                           @Size(max = 200) String address, @Size(max = 80) String city,
                           @Size(max = 80) String region, @Pattern(regexp = "[1-9][0-9]{5}|") String pincode,
                           @Size(max = 400) String giftMessage) {}
    public record VerifyPayment(@NotBlank @Size(max = 100) String paymentId,
                                @NotBlank @Size(max = 100) String providerOrderId,
                                @NotBlank @Pattern(regexp = "[a-fA-F0-9]{64}") String signature) {}
    public record SeatRequest(@NotNull LocalDate day, @Min(10) @Max(19) int hour, @Min(1) @Max(4) int seats) {}
    public record ProductInput(@Min(0) long version, @NotBlank @Size(max = 120) String title,
                               @Size(max = 100) String author, @NotNull Kind kind,
                               @NotBlank @Size(max = 50) String genre,
                               @NotBlank @Size(max = 1500) String description,
                               @Min(100) @Max(10000000) long pricePaise,
                               @Min(0) @Max(100000) long rentalDailyPaise,
                               @Min(0) @Max(10000) int stock, @Min(0) @Max(10000) int rentalStock,
                               boolean active,
                               @NotNull @Pattern(regexp = "sage|rose|ochre|lavender|cream") String colour) {}
    public record Transition(@NotNull State state) {}
    public record OrderView(String id, State state, Fulfilment fulfilment, String deliveryKind, long totalPaise,
                            long shippingPaise, long depositPaise, Instant createdAt, Instant expiresAt,
                            String providerOrderId, String paymentId, String customerName, String email,
                            String phone, String address, String city, String region, String pincode,
                            String giftMessage, String shipmentId, String shippingStatus,
                            String emailStatus, String smsStatus, boolean rentalsReturned,
                            String depositRefundId, List<OrderLine> items) {}
    public record BookingView(String id, String customerName, LocalDate day, int hour, int seats, boolean cancelled) {}
    public record SlotView(LocalDate day, int hour, int available) {}
}
