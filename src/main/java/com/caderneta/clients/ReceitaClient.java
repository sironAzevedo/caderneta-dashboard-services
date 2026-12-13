package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ReceitaResumoAnualResponse;
import com.caderneta.model.ReceitaResumoResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.function.Function;

@Slf4j
@Component
public class ReceitaClient {
    private static final String KEY = "receita";

    private final WebClient webClient;
    private final ExternalApiConfig.ProductConfig.retryConfig retry;
    private final ReactiveCircuitBreaker circuitBreaker;

    public ReceitaClient(
            @Qualifier("integrationClients") Map<String, WebClient> integrationClients,
            ExternalApiConfig config,
            ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory
    ) {
        this.webClient = integrationClients.get(KEY);
        ExternalApiConfig.ProductConfig productConfig = config.getApi().get(KEY);
        this.retry = productConfig != null ? productConfig.getRetry() : null;
        this.circuitBreaker = circuitBreakerFactory != null ? circuitBreakerFactory.create(KEY) : null;
    }

    public Mono<ReceitaResumoResult> getResumoAnual(String email, int ano, HeaderInfoDTO headerInfo) {
        if (webClient == null) {
            log.warn("WebClient 'receita' não configurado. Sinalizando receita como INDISPONIVEL.");
            return Mono.just(ReceitaResumoResult.indisponivel());
        }

        log.info("Buscando resumo anual de receitas. email={}, ano={}", email, ano);
        Mono<ReceitaResumoResult> call = webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{email}/resumo-anual")
                        .queryParam("ano", ano)
                        .build(email))
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToMono(ReceitaResumoAnualResponse.class)
                .defaultIfEmpty(ReceitaResumoAnualResponse.empty(ano))
                .map(resumo -> ReceitaResumoResult.disponivel(resumo, ano));

        if (retry != null) {
            call = call.retryWhen(ClientResilienceSupport.retrySpec(retry));
        }

        return runWithCircuitBreaker(call, e -> {
            log.warn("Fallback receita-service ativado (resumo-anual). email={}, ano={}, erro={}", email, ano, e.getMessage());
            return Mono.just(ReceitaResumoResult.indisponivel());
        });
    }

    private <T> Mono<T> runWithCircuitBreaker(Mono<T> call, Function<Throwable, Mono<T>> fallback) {
        if (circuitBreaker != null) {
            return circuitBreaker.run(call, fallback);
        }
        return call.onErrorResume(fallback);
    }
}
