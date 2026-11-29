package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import com.caderneta.model.CategoriaResponse;
import com.caderneta.model.FaturaListUserResponse;
import com.caderneta.model.HeaderInfoDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class FaturaClient {
    private static final String KEY = "fatura";

    private final WebClient webClient;
    private final ExternalApiConfig.ProductConfig.retryConfig retry;
    private final ReactiveCircuitBreaker circuitBreaker;

    public FaturaClient(@Qualifier("integrationClients") Map<String, WebClient> integrationClients,
                        ExternalApiConfig config,
                        ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.webClient = integrationClients.get(KEY);
        this.retry = config.getApi().get(KEY).getRetry();
        this.circuitBreaker = circuitBreakerFactory != null ? circuitBreakerFactory.create(KEY) : null;
    }

    public Mono<List<CategoriaResponse>> getCategoria(String email, HeaderInfoDTO headerInfo) {
        log.info("Buscando categoria do usuario: {}", email);
        Mono<List<CategoriaResponse>> call = webClient.get()
                .uri("/{email}/categoria", email)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(CategoriaResponse.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar categoria. email={}. Error: {}", email, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Mono<List<FaturaListUserResponse>> getFaturas(String email, HeaderInfoDTO headerInfo) {
        log.info("Buscando faturas do usuario: {}", email);
        Mono<List<FaturaListUserResponse>> call = webClient.get()
                .uri("/{email}", email)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(FaturaListUserResponse.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar faturas. email={}. Error: {}", email, e.getMessage());
            return Mono.just(List.of());
        });
    }

    private <T> Mono<T> runWithCircuitBreaker(Mono<T> call, java.util.function.Function<Throwable, Mono<T>> fallback) {
        if (circuitBreaker != null) {
            return circuitBreaker.run(call, fallback);
        }
        return call.onErrorResume(fallback);
    }
}
