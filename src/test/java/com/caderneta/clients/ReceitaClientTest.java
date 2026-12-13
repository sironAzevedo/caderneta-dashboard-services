package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ReceitaResumoResult;
import com.caderneta.model.enums.ReceitaStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReceitaClientTest {

    private static final HeaderInfoDTO HEADER = new HeaderInfoDTO("tx-receita-test", "Bearer token");

    private ReceitaClient buildClient(ExchangeFunction exchangeFunction, int maxAttempts) {
        WebClient webClient = WebClient.builder().exchangeFunction(exchangeFunction).build();

        ExternalApiConfig config = new ExternalApiConfig();
        ExternalApiConfig.ProductConfig productConfig = new ExternalApiConfig.ProductConfig();
        ExternalApiConfig.ProductConfig.retryConfig retry = new ExternalApiConfig.ProductConfig.retryConfig();
        retry.setMaxAttempts(maxAttempts);
        retry.setBackoffMs(5);
        retry.setJitter(0.0);
        productConfig.setRetry(retry);
        config.setApi(Map.of("receita", productConfig));

        ReactiveCircuitBreakerFactory<?, ?> cbFactory = mock(ReactiveCircuitBreakerFactory.class);
        ReactiveCircuitBreaker cb = mock(ReactiveCircuitBreaker.class);
        when(cbFactory.create("receita")).thenReturn(cb);
        when(cb.run(any(Mono.class), any(Function.class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Mono<Object> mono = invocation.getArgument(0);
            @SuppressWarnings("unchecked")
            Function<Throwable, Mono<Object>> fallback = invocation.getArgument(1);
            return mono.onErrorResume(fallback);
        });

        return new ReceitaClient(Map.of("receita", webClient), config, cbFactory);
    }

    @Test
    @DisplayName("Zero real: receita-service responde 200 com R$ 0 e retorna DISPONIVEL")
    void getResumoAnual_zeroReal_retornaDisponivelComZero() {
        String zeroJson = """
                {
                  "ano": 2026,
                  "totalRecebido": 0,
                  "totalPrevisto": 0,
                  "totalGeral": 0,
                  "mediaMensal": 0,
                  "percentualFixa": 0,
                  "percentualVariavel": 0,
                  "meses": []
                }
                """;
        ExchangeFunction exchange = request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body(zeroJson)
                        .build()
        );

        ReceitaClient client = buildClient(exchange, 1);
        ReceitaResumoResult result = client.getResumoAnual("user@email.com", 2026, HEADER).block();

        assertNotNull(result);
        assertEquals(ReceitaStatus.DISPONIVEL, result.status());
        assertTrue(result.isDisponivel());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.resumo().totalGeral()));
    }

    @Test
    @DisplayName("Falha 503: receita-service responde HTTP 503 e retorna INDISPONIVEL apos retry e circuit breaker")
    void getResumoAnual_http503_retornaIndisponivel() {
        AtomicInteger attempts = new AtomicInteger(0);
        ExchangeFunction exchange = request -> {
            attempts.incrementAndGet();
            return Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE).body("Service Unavailable").build());
        };

        ReceitaClient client = buildClient(exchange, 2);
        ReceitaResumoResult result = client.getResumoAnual("user@email.com", 2026, HEADER).block();

        assertNotNull(result);
        assertEquals(ReceitaStatus.INDISPONIVEL, result.status());
        assertFalse(result.isDisponivel());
        assertNull(result.resumo());
        assertTrue(attempts.get() >= 2, "Retry deve ter sido acionado para HTTP 503");
    }

    @Test
    @DisplayName("Timeout: chamada excede timeout e retorna INDISPONIVEL sem mascarar como zero")
    void getResumoAnual_timeout_retornaIndisponivel() {
        ExchangeFunction exchange = request -> Mono.error(new TimeoutException("Read timeout excedido"));

        ReceitaClient client = buildClient(exchange, 1);
        ReceitaResumoResult result = client.getResumoAnual("user@email.com", 2026, HEADER).block();

        assertNotNull(result);
        assertEquals(ReceitaStatus.INDISPONIVEL, result.status());
        assertFalse(result.isDisponivel());
        assertNull(result.resumo());
    }

    @Test
    @DisplayName("Recuperacao apos falha: 503 seguido de 200 com R$ 3.000 retorna DISPONIVEL na chamada seguinte")
    void getResumoAnual_recuperacaoAposFalha_retornaDisponivel() {
        String okJson = """
                {
                  "ano": 2026,
                  "totalRecebido": 3000.00,
                  "totalPrevisto": 0,
                  "totalGeral": 3000.00,
                  "mediaMensal": 250.00,
                  "percentualFixa": 100,
                  "percentualVariavel": 0,
                  "meses": [{"mes": 10, "totalRecebido": 3000.00, "totalPrevisto": 0, "quantidade": 1}]
                }
                """;
        AtomicInteger callCount = new AtomicInteger(0);
        ExchangeFunction exchange = request -> {
            if (callCount.incrementAndGet() == 1) {
                return Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE).body("503").build());
            }
            return Mono.just(
                    ClientResponse.create(HttpStatus.OK)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                            .body(okJson)
                            .build()
            );
        };

        // maxAttempts = 0 (sem retry na mesma chamada) para validar 1a chamada = falha e 2a = recuperacao
        WebClient webClient = WebClient.builder().exchangeFunction(exchange).build();
        ExternalApiConfig config = new ExternalApiConfig();
        config.setApi(Map.of());
        ReactiveCircuitBreakerFactory<?, ?> cbFactory = mock(ReactiveCircuitBreakerFactory.class);
        ReactiveCircuitBreaker cb = mock(ReactiveCircuitBreaker.class);
        when(cbFactory.create("receita")).thenReturn(cb);
        when(cb.run(any(Mono.class), any(Function.class))).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Mono<Object> mono = invocation.getArgument(0);
            @SuppressWarnings("unchecked")
            Function<Throwable, Mono<Object>> fallback = invocation.getArgument(1);
            return mono.onErrorResume(fallback);
        });

        ReceitaClient client = new ReceitaClient(Map.of("receita", webClient), config, cbFactory);

        ReceitaResumoResult first = client.getResumoAnual("user@email.com", 2026, HEADER).block();
        assertEquals(ReceitaStatus.INDISPONIVEL, first.status());

        ReceitaResumoResult second = client.getResumoAnual("user@email.com", 2026, HEADER).block();
        assertEquals(ReceitaStatus.DISPONIVEL, second.status());
        assertEquals(0, new BigDecimal("3000.00").compareTo(second.resumo().totalGeral()));
        verify(cbFactory).create("receita");
    }
}
