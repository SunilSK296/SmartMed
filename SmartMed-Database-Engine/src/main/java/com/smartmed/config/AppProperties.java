package com.smartmed.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Type-safe binding of the {@code smartmed.*} configuration (see application.yml). */
@ConfigurationProperties(prefix = "smartmed")
public record AppProperties(Jwt jwt, Cors cors, List<String> departments, Engine engine, Database database,
                            Priority priority, Restock restock, Monitor monitor, Notifications notifications,
                            Metrics metrics, Seed seed, Demo demo) {

    public record Jwt(String secret, Duration expiration) { }

    public record Cors(String allowedOrigins) { }

    public record Engine(int workers, int queueCapacity, int maxAttempts, long lockTimeoutMs,
                         long retryBaseDelayMs, long requestWaitMs) { }

    public record Database(boolean transactions) { }

    public record Priority(Weights weights, double coverHorizonDays, double emergencyDefaultScore) {
        public record Weights(double stock, double consumption, double criticality, double expiry) { }
    }

    public record Restock(int rejectionCooldownHours, double targetStockMultiplier, int targetDaysOfCover) { }

    public record Monitor(String expirySweepCron, int consumptionWindowDays) { }

    public record Notifications(int maxAttempts, long retryDelayMs, long dispatchIntervalMs) { }

    public record Metrics(long broadcastIntervalMs) { }

    public record Seed(boolean enabled, boolean reset, int historyDays) { }

    public record Demo(boolean enabled) { }
}
