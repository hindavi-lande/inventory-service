package com.example.inventory.config;

import com.example.inventory.entity.PaymentStatus;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
@ConfigurationProperties(prefix = "payment")
public class PaymentProperties {

    private String provider = "stripe";
    private List<String> supportedCurrencies = new ArrayList<>(List.of("USD", "EUR", "GBP", "INR", "CAD", "AUD"));
    private Stripe stripe = new Stripe();
    private Mock mock = new Mock();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public List<String> getSupportedCurrencies() {
        return supportedCurrencies;
    }

    public void setSupportedCurrencies(List<String> supportedCurrencies) {
        this.supportedCurrencies = supportedCurrencies;
    }

    public Stripe getStripe() {
        return stripe;
    }

    public void setStripe(Stripe stripe) {
        this.stripe = stripe;
    }

    public Mock getMock() {
        return mock;
    }

    public void setMock(Mock mock) {
        this.mock = mock;
    }

    public boolean isSupportedCurrency(String currency) {
        if (currency == null) {
            return false;
        }
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        return supportedCurrencies.stream()
                .anyMatch(c -> c != null && c.trim().equalsIgnoreCase(normalized));
    }

    public static class Stripe {

        private String apiKey = "sk_test_placeholder";
        private String webhookSecret = "whsec_placeholder";

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }
    }

    public static class Mock {

        private String webhookSecret = "whsec_mock_placeholder";
        private PaymentStatus initialStatus = PaymentStatus.CAPTURED;

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }

        public PaymentStatus getInitialStatus() {
            return initialStatus;
        }

        public void setInitialStatus(PaymentStatus initialStatus) {
            this.initialStatus = initialStatus;
        }
    }
}
