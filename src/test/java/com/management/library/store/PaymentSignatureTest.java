package com.management.library.store;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

class PaymentSignatureTest {
    @Test void authenticSignatureAcceptedAndTamperedPayloadRejected() throws Exception {
        Providers providers = new Providers(new StoreConfig.Settings(new MockEnvironment()));
        String secret = "test-fixture-secret", body = "{\"event\":\"payment.captured\"}";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        providers.verifySignature(body, signature, secret);
        assertThatThrownBy(() -> providers.verifySignature(body + " ", signature, secret))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Invalid payment signature");
        assertThatThrownBy(() -> providers.verifySignature(body, "bad", secret)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> providers.verifySignature(body, signature, "")).isInstanceOf(ResponseStatusException.class);
    }
}
