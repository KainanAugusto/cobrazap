package br.com.cobrazap.shared;

import io.vertx.core.http.HttpServerRequest;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rate limiting por IP (hardening OWASP — doc 08 §4): janela fixa de 1 minuto.
 * Protege os endpoints sem autenticação — brute force de login (`/api/v1/auth/*`) e flood
 * de webhooks (`/webhooks/*`). Endpoints autenticados já têm o JWT como barreira.
 *
 * Implementação in-memory: suficiente para o MVP single-instance (doc 04: 1 VPS).
 * TODO(multi-instancia): trocar o contador por Redis (INCR+EXPIRE) quando houver mais de
 *  uma réplica do backend — o lease Redis dos jobs já dá o padrão.
 */
@Provider
@PreMatching
public class RateLimitFilter implements ContainerRequestFilter {

    private static final Logger LOG = Logger.getLogger(RateLimitFilter.class);

    @Context
    HttpServerRequest request;

    @ConfigProperty(name = "cobrazap.rate-limit.auth-per-minute", defaultValue = "30")
    int authPerMinute;

    @ConfigProperty(name = "cobrazap.rate-limit.webhook-per-minute", defaultValue = "240")
    int webhookPerMinute;

    /** chave "bucket:ip:minutoEpoch" → contador. Limpa janelas antigas a cada passagem. */
    private final ConcurrentHashMap<String, AtomicInteger> counters = new ConcurrentHashMap<>();
    private volatile long lastPrunedMinute = 0;

    @Override
    public void filter(ContainerRequestContext ctx) {
        String path = ctx.getUriInfo().getPath();
        int limit;
        String bucket;
        if (path.startsWith("api/v1/auth/") || path.startsWith("/api/v1/auth/")) {
            bucket = "auth";
            limit = authPerMinute;
        } else if (path.startsWith("webhooks/") || path.startsWith("/webhooks/")) {
            bucket = "webhook";
            limit = webhookPerMinute;
        } else {
            return;
        }

        long minute = System.currentTimeMillis() / 60_000;
        prune(minute);
        String key = bucket + ":" + clientIp() + ":" + minute;
        int count = counters.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
        if (count > limit) {
            if (count == limit + 1) { // loga só na virada, sem inundar o log
                LOG.warnf("rate limit %s excedido por %s (%d/min)", bucket, clientIp(), limit);
            }
            ctx.abortWith(Response.status(429)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(Map.of(
                            "type", "https://cobrazap.com.br/problems/rate-limited",
                            "title", "Muitas requisições",
                            "status", 429,
                            "detail", "Aguarde um instante e tente novamente."))
                    .build());
        }
    }

    /** Atrás do nginx (docker-compose), o IP real vem no X-Forwarded-For (primeiro hop). */
    private String clientIp() {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.remoteAddress() == null ? "unknown" : request.remoteAddress().host();
    }

    /** Remove contadores de janelas passadas (1x por minuto). */
    private void prune(long currentMinute) {
        if (currentMinute == lastPrunedMinute) {
            return;
        }
        lastPrunedMinute = currentMinute;
        counters.keySet().removeIf(key ->
                Long.parseLong(key.substring(key.lastIndexOf(':') + 1)) < currentMinute);
    }
}
