package com.management.library.store;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Duration;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import static com.management.library.store.Domain.*;

@Component
public class Providers {
    private final StoreConfig.Settings settings;
    private final RestClient client;
    public Providers(StoreConfig.Settings settings) {
        this.settings = settings;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.client = RestClient.builder().requestFactory(factory).build();
    }
    private ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
    }
    private JsonNode post(String url, Object body, java.util.function.Consumer<HttpHeaders> headers) {
        try {
            JsonNode result = client.post().uri(url).headers(headers).contentType(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(JsonNode.class);
            if (result == null) throw unavailable("Provider returned an empty response. Contact the store before retrying.");
            return result;
        } catch (RestClientException error) {
            throw unavailable("Provider request failed or timed out. The store must reconcile uncertain requests before retrying.");
        }
    }
    private JsonNode razorpayGet(String path) {
        try {
            JsonNode result = client.get().uri("https://api.razorpay.com/v1/" + path)
                .headers(h -> h.setBasicAuth(settings.text("razorpay-key"), settings.text("razorpay-secret")))
                .retrieve().body(JsonNode.class);
            if (result == null) throw unavailable("Payment verification returned no response.");
            return result;
        } catch (RestClientException error) {
            throw unavailable("Payment verification is unavailable. Your payment has not been marked successful.");
        }
    }
    public String createPaymentOrder(ShopOrder order) {
        if (!settings.payments()) throw unavailable("Online payments are not configured. No payment or order has been accepted.");
        JsonNode response = post("https://api.razorpay.com/v1/orders",
            Map.of("amount", order.totalPaise, "currency", "INR", "receipt", order.id),
            h -> h.setBasicAuth(settings.text("razorpay-key"), settings.text("razorpay-secret")));
        String id = response.path("id").asText();
        if (!id.matches("order_[A-Za-z0-9]+")) throw unavailable("Payment provider returned an invalid order.");
        return id;
    }
    public void verifySignature(String message, String signature, String secret) {
        if (secret.isBlank()) throw unavailable("Payment signature verification is not configured.");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            if (signature == null || !signature.matches("[a-fA-F0-9]{64}") ||
                !MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment signature.");
            }
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC verification unavailable", error);
        }
    }
    public void verifyCheckout(String orderId, String paymentId, String signature) {
        verifySignature(orderId + "|" + paymentId, signature, settings.text("razorpay-secret"));
    }
    public void verifyWebhook(String body, String signature) {
        verifySignature(body, signature, settings.text("razorpay-webhook-secret"));
    }
    public void verifyCaptured(ShopOrder order, String paymentId) {
        if (!paymentId.matches("pay_[A-Za-z0-9]+")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment ID.");
        JsonNode payment = razorpayGet("payments/" + paymentId);
        if (!payment.path("order_id").asText().equals(order.providerOrderId) ||
            !"captured".equals(payment.path("status").asText()) ||
            !"INR".equals(payment.path("currency").asText()) ||
            payment.path("amount").asLong(-1) != order.totalPaise) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not captured for this order and amount.");
        }
    }
    public String refundDeposit(ShopOrder order) {
        JsonNode result = post("https://api.razorpay.com/v1/payments/" + order.paymentId + "/refund",
            Map.of("amount", order.depositPaise, "speed", "normal", "notes", Map.of("reason", "Rental deposit", "store_order", order.id)),
            h -> {
                h.setBasicAuth(settings.text("razorpay-key"), settings.text("razorpay-secret"));
                h.set("X-Refund-Idempotency", "deposit-" + order.id);
            });
        String id = result.path("id").asText();
        if (!id.startsWith("rfnd_")) throw unavailable("Refund was not acknowledged; reconcile in Razorpay.");
        return id;
    }
    public boolean serviceable(String pincode) {
        if (!settings.shipping()) throw unavailable("Delivery is not configured. Choose store pickup.");
        try {
            JsonNode response = client.get().uri("https://apiv2.shiprocket.in/v1/external/courier/serviceability/?pickup_postcode={pickup}&delivery_postcode={delivery}&cod=0&weight={weight}",
                    settings.text("pickup-pincode"), pincode, settings.text("shipping-weight-kg"))
                .headers(h -> h.setBearerAuth(settings.text("shiprocket-token"))).retrieve().body(JsonNode.class);
            return response != null && response.path("data").path("available_courier_companies").isArray()
                && !response.path("data").path("available_courier_companies").isEmpty();
        } catch (RestClientException error) {
            throw unavailable("Delivery availability could not be checked. Try again later or choose pickup.");
        }
    }
    public String createShipment(ShopOrder order) {
        if (!settings.shipping()) throw unavailable("Shiprocket is not configured.");
        List<Map<String, Object>> items = order.items.stream().map(line -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", line.title); item.put("sku", "PP-" + line.productId + "-" + line.mode);
            item.put("units", line.quantity);
            item.put("selling_price", java.math.BigDecimal.valueOf(line.unitPaise, 2));
            return item;
        }).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order_id", order.id);
        body.put("order_date", java.time.LocalDateTime.ofInstant(order.createdAt, java.time.ZoneId.of("Asia/Kolkata")).toString());
        body.put("pickup_location", settings.text("shiprocket-pickup"));
        body.put("billing_customer_name", order.customerName); body.put("billing_last_name", "");
        body.put("billing_address", order.address); body.put("billing_city", order.city);
        body.put("billing_pincode", order.pincode); body.put("billing_state", order.region);
        body.put("billing_country", "India"); body.put("billing_email", order.email);
        body.put("billing_phone", order.phone.substring(3)); body.put("shipping_is_billing", true);
        body.put("order_items", items); body.put("payment_method", "Prepaid");
        body.put("sub_total", java.math.BigDecimal.valueOf(order.totalPaise - order.shippingPaise - order.depositPaise, 2));
        body.put("shipping_charges", java.math.BigDecimal.valueOf(order.shippingPaise, 2));
        body.put("length", Double.parseDouble(settings.text("shipping-length-cm")));
        body.put("breadth", Double.parseDouble(settings.text("shipping-width-cm")));
        body.put("height", Double.parseDouble(settings.text("shipping-height-cm")));
        body.put("weight", Double.parseDouble(settings.text("shipping-weight-kg")));
        JsonNode result = post("https://apiv2.shiprocket.in/v1/external/orders/create/adhoc", body,
            h -> h.setBearerAuth(settings.text("shiprocket-token")));
        String id = result.path("shipment_id").asText();
        if (id.isBlank() || id.equals("0")) throw unavailable("Shipment was not acknowledged. Reconcile in Shiprocket.");
        return id;
    }
    public String email(ShopOrder order) {
        if (!settings.configured("resend-key", "email-from")) return "NOT_CONFIGURED";
        post("https://api.resend.com/emails",
            Map.of("from", settings.text("email-from"), "to", List.of(order.email),
                "subject", "Petals & Pages order " + order.id.substring(0, 8),
                "text", "Hello " + order.customerName + ", your payment is confirmed. Order: " + order.id +
                    ". Total INR " + java.math.BigDecimal.valueOf(order.totalPaise, 2) +
                    ". Sign in to your account for fulfilment and rental details."),
            h -> { h.setBearerAuth(settings.text("resend-key")); h.set("Idempotency-Key", "order-" + order.id); });
        return "ACCEPTED";
    }
    public String sms(ShopOrder order) {
        if (!settings.configured("twilio-sid", "twilio-token", "twilio-from")) return "NOT_CONFIGURED";
        var body = new LinkedMultiValueMap<String, String>();
        body.add("To", order.phone); body.add("From", settings.text("twilio-from"));
        body.add("Body", "Petals & Pages: payment confirmed for order " + order.id.substring(0, 8) + ". Sign in for details.");
        try {
            JsonNode result = client.post()
                .uri("https://api.twilio.com/2010-04-01/Accounts/" + settings.text("twilio-sid") + "/Messages.json")
                .headers(h -> h.setBasicAuth(settings.text("twilio-sid"), settings.text("twilio-token")))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(body).retrieve().body(JsonNode.class);
            if (result == null || result.path("sid").asText().isBlank()) throw unavailable("SMS was not acknowledged.");
            return "ACCEPTED";
        } catch (RestClientException error) {
            throw unavailable("SMS provider request failed or timed out.");
        }
    }
}
