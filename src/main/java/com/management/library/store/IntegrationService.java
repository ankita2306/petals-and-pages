package com.management.library.store;

import jakarta.persistence.EntityManager;
import java.util.function.Function;
import org.slf4j.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static com.management.library.store.Domain.*;

@Service
public class IntegrationService {
    private static final Logger log = LoggerFactory.getLogger(IntegrationService.class);
    private final StoreService store;
    private final Providers providers;
    private final TransactionTemplate tx;
    private final EntityManager em;
    public IntegrationService(StoreService store, Providers providers, TransactionTemplate tx, EntityManager em) {
        this.store = store; this.providers = providers; this.tx = tx; this.em = em;
    }
    private ShopOrder snapshot(String id) {
        return tx.execute(status -> {
            ShopOrder order = store.lockedOrder(id);
            order.items.size();
            em.detach(order);
            return order;
        });
    }
    public void notifyPaid(String id) {
        ShopOrder order = snapshot(id);
        if (order.state == State.PENDING_PAYMENT || order.state == State.CANCELLED || order.state == State.PAYMENT_REVIEW) return;
        send(id, true, providers::email);
        send(id, false, providers::sms);
    }
    private void send(String id, boolean email, Function<ShopOrder, String> action) {
        boolean claimed = Boolean.TRUE.equals(tx.execute(status -> {
            ShopOrder order = store.lockedOrder(id);
            String current = email ? order.emailStatus : order.smsStatus;
            if (!current.equals("NOT_SENT") && !current.equals("NOT_CONFIGURED")) return false;
            if (email) order.emailStatus = "REQUESTING"; else order.smsStatus = "REQUESTING";
            return true;
        }));
        if (!claimed) return;
        String result;
        try { result = action.apply(snapshot(id)); }
        catch (ResponseStatusException error) {
            result = "REVIEW_REQUIRED";
            log.warn("Notification provider requires review: order={}, channel={}", id, email ? "email" : "sms");
        }
        String finalResult = result;
        tx.executeWithoutResult(status -> {
            ShopOrder order = store.lockedOrder(id);
            if (email) order.emailStatus = finalResult; else order.smsStatus = finalResult;
        });
    }
    public void shipment(String id) {
        tx.executeWithoutResult(status -> {
            ShopOrder order = store.lockedOrder(id);
            if (!"COURIER".equals(order.deliveryKind) || order.state != State.PACKING ||
                !order.shippingStatus.equals("NOT_REQUESTED")) throw StoreService.conflict("Shipment cannot be requested in this state.");
            order.shippingStatus = "REQUESTING";
        });
        try {
            String shipment = providers.createShipment(snapshot(id));
            tx.executeWithoutResult(status -> {
                ShopOrder order = store.lockedOrder(id); order.shipmentId = shipment; order.shippingStatus = "CREATED";
            });
        } catch (ResponseStatusException error) {
            tx.executeWithoutResult(status -> store.lockedOrder(id).shippingStatus = "REVIEW_REQUIRED");
            log.warn("Shipment requires provider reconciliation: order={}", id);
            throw error;
        }
    }
    public void refundDeposit(String id) {
        tx.executeWithoutResult(status -> {
            ShopOrder order = store.lockedOrder(id);
            if (!order.rentalsReturned || order.depositPaise <= 0 || order.depositRefundId != null) {
                throw StoreService.conflict("Return rentals first; an existing refund request must be reconciled, not retried.");
            }
            order.depositRefundId = "REQUESTING";
        });
        try {
            String refund = providers.refundDeposit(snapshot(id));
            tx.executeWithoutResult(status -> store.lockedOrder(id).depositRefundId = refund);
        } catch (ResponseStatusException error) {
            tx.executeWithoutResult(status -> store.lockedOrder(id).depositRefundId = "REVIEW_REQUIRED");
            log.warn("Deposit refund requires provider reconciliation: order={}", id);
            throw error;
        }
    }
}
