package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import io.netty.handler.timeout.ReadTimeoutException;
import io.netty.handler.timeout.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.Exceptions;
import reactor.util.retry.Retry;
import reactor.util.retry.RetryBackoffSpec;

import java.time.Duration;

/**
 * Shared retry policy and transient-error classification for integration WebClients.
 */
@Slf4j
public final class ClientResilienceSupport {

    private ClientResilienceSupport() {
    }

    public static RetryBackoffSpec retrySpec(ExternalApiConfig.ProductConfig.retryConfig retry) {
        return Retry.backoff(retry.getMaxAttempts(), Duration.ofMillis(retry.getBackoffMs()))
                .jitter(retry.getJitter())
                .filter(ClientResilienceSupport::isRetryableError)
                .doBeforeRetry(retrySignal ->
                        log.warn(
                                "Retry [{}] - tentativa {}",
                                retrySignal.failure().getClass().getSimpleName(),
                                retrySignal.totalRetries() + 1
                        )
                )
                .onRetryExhaustedThrow((spec, signal) -> {
                    log.error(
                            "Retry esgotado para integração após {} tentativas",
                            retry.getMaxAttempts()
                    );
                    return signal.failure();
                });
    }

    public static boolean isRetryableError(Throwable throwable) {
        Throwable unwrapped = Exceptions.unwrap(throwable);

        if (unwrapped instanceof ReadTimeoutException || unwrapped instanceof TimeoutException) {
            return true;
        }

        if (unwrapped != null && "reactor.netty.http.client.PrematureCloseException".equals(unwrapped.getClass().getName())) {
            return true;
        }

        Throwable cause = unwrapped;
        while (cause != null) {
            if (cause instanceof ReadTimeoutException || cause instanceof TimeoutException) {
                return true;
            }
            cause = cause.getCause();
        }

        if (unwrapped instanceof WebClientResponseException ex) {
            return ex.getStatusCode().is5xxServerError();
        }

        return false;
    }
}
