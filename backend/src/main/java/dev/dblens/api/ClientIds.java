package dev.dblens.api;

import java.util.function.UnaryOperator;

/**
 * Works out who a visitor is, for the free demo's per-visitor allowance. Behind a platform edge such as
 * Cloudflare (Render), a header like True-Client-IP carries the visitor's address and can't be forged;
 * X-Forwarded-For can be, because proxies append to whatever the client sent. Without either, the
 * connection's address is used.
 */
final class ClientIds {

    private ClientIds() {}

    /**
     * @param remoteAddr        the TCP peer address
     * @param header            reads a request header (null if absent)
     * @param clientIpHeader    trusted header to use first, or blank for none
     * @param trustForwardedFor whether to fall back to the first X-Forwarded-For entry
     */
    static String resolve(String remoteAddr, UnaryOperator<String> header, String clientIpHeader, boolean trustForwardedFor) {
        if (clientIpHeader != null && !clientIpHeader.isBlank()) {
            String value = header.apply(clientIpHeader.strip());
            if (value != null && !value.isBlank()) {
                return value.split(",")[0].strip();
            }
        }
        if (trustForwardedFor) {
            String forwarded = header.apply("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].strip();
            }
        }
        return remoteAddr;
    }
}
