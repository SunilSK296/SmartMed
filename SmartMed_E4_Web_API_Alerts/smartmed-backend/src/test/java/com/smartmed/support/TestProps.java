package com.smartmed.support;

import com.smartmed.config.AppProperties;
import java.time.Duration;
import java.util.List;

/** Builds an {@link AppProperties} for unit tests (no Spring context needed). */
public final class TestProps {

    private TestProps() {
    }

    public static AppProperties props() {
        return new AppProperties(
                new AppProperties.Jwt("unit-test-secret-key-that-is-at-least-32-chars-long!", Duration.ofHours(1)),
                new AppProperties.Cors("http://localhost:5173"),
                List.of("Emergency", "ICU", "Surgery", "Pediatrics", "General Ward"),
                new AppProperties.Engine(8, 1000, 4, 5000, 10, 5000),
                new AppProperties.Database(false),
                new AppProperties.Priority(new AppProperties.Priority.Weights(0.4, 0.25, 0.2, 0.15), 14, 1000),
                new AppProperties.Restock(24, 3, 30),
                new AppProperties.Monitor("0 0 * * * *", 30),
                new AppProperties.Notifications(5, 5000, 2000),
                new AppProperties.Metrics(3000),
                new AppProperties.Seed(false, false, 30),
                new AppProperties.Demo(true));
    }
}
