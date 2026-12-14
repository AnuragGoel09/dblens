package dev.dblens.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class ClientIdsTest {

    private static UnaryOperator<String> headers(Map<String, String> values) {
        return name -> values.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    @Test
    void usesThePlatformHeaderFirstSoForgedForwardedForIsIgnored() {
        var h = headers(Map.of("True-Client-IP", "203.0.113.7", "X-Forwarded-For", "1.2.3.4, 203.0.113.7"));
        assertEquals("203.0.113.7", ClientIds.resolve("10.0.0.1", h, "True-Client-IP", true));
    }

    @Test
    void fallsBackToForwardedForOnlyWhenTrusted() {
        var h = headers(Map.of("X-Forwarded-For", "198.51.100.2, 10.0.0.9"));
        assertEquals("198.51.100.2", ClientIds.resolve("10.0.0.1", h, null, true));
        assertEquals("10.0.0.1", ClientIds.resolve("10.0.0.1", h, null, false));
    }

    @Test
    void usesTheConnectionAddressWhenNoHeaderIsPresent() {
        assertEquals("10.0.0.1", ClientIds.resolve("10.0.0.1", headers(Map.of()), "True-Client-IP", true));
        assertEquals("10.0.0.1", ClientIds.resolve("10.0.0.1", headers(Map.of("True-Client-IP", " ")), "True-Client-IP", false));
    }
}
