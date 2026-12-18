package com.paymentsim.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HmacSignatureUtilTest {

    @Test
    void signsAndVerifiesPayloadWithConstantTimeComparison() {
        String secret = "test-secret";
        String payload = "{\"eventId\":\"evt-1\"}";

        String signature = HmacSignatureUtil.sign(payload, secret);

        assertThat(HmacSignatureUtil.verify(payload, signature, secret)).isTrue();
        assertThat(HmacSignatureUtil.verify(payload, signature.toUpperCase(), secret)).isTrue();
        assertThat(HmacSignatureUtil.verify("{\"eventId\":\"evt-2\"}", signature, secret)).isFalse();
        assertThat(HmacSignatureUtil.verify(payload, "wrong", secret)).isFalse();
        assertThat(HmacSignatureUtil.verify(payload, null, secret)).isFalse();
        assertThat(HmacSignatureUtil.verify(payload, "   ", secret)).isFalse();
    }
}
