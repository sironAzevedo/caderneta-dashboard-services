package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ProximasFaturasResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FaturaRecuperadaClientTest {

    @Test
    @DisplayName("Deve retornar ProximasFaturasResponse vazio no fallback de getFaturasPorMes em vez de Mono.empty")
    void getFaturasPorMes_erro5xx_retornaFallbackNaoVazio() {
        ExchangeFunction exchangeFunction = request -> Mono.just(
                ClientResponse.create(HttpStatus.INTERNAL_SERVER_ERROR).body("erro").build()
        );
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();

        ExternalApiConfig config = new ExternalApiConfig();
        ExternalApiConfig.ProductConfig productConfig = new ExternalApiConfig.ProductConfig();
        ExternalApiConfig.ProductConfig.retryConfig retry = new ExternalApiConfig.ProductConfig.retryConfig();
        retry.setMaxAttempts(1);
        retry.setBackoffMs(10);
        retry.setJitter(0.0);
        productConfig.setRetry(retry);
        config.setApi(Map.of("fatura-recuperada", productConfig));

        ReactiveCircuitBreakerFactory<?, ?> cbFactory = mock(ReactiveCircuitBreakerFactory.class);
        ReactiveCircuitBreaker cb = mock(ReactiveCircuitBreaker.class);
        when(cbFactory.create("fatura-recuperada")).thenReturn(cb);
        when(cb.run(any(Mono.class), any(Function.class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Mono<Object> mono = invocation.getArgument(0);
            @SuppressWarnings("unchecked")
            Function<Throwable, Mono<Object>> fallback = invocation.getArgument(1);
            return mono.onErrorResume(fallback);
        });

        FaturaRecuperadaClient client = new FaturaRecuperadaClient(
                Map.of("fatura-recuperada", webClient),
                config,
                cbFactory
        );

        ProximasFaturasResponse response = client
                .getFaturasPorMes("user@email.com", 10, 2026, new HeaderInfoDTO("tx", "Bearer x"), null)
                .block();

        assertNotNull(response);
        assertNotNull(response.faturas());
        assertTrue(response.faturas().isEmpty());
        assertEquals("0,00", response.valorTotal());
        verify(cbFactory).create("fatura-recuperada");
        verify(cb).run(any(Mono.class), any(Function.class));
    }
}
