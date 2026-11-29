package com.caderneta.config;

import com.caderneta.model.CategoriaResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebClientConfigTest {

    @Test
    @DisplayName("Deve preservar streaming de Flux em respostas 2xx sem consumir o body")
    void webClientBuilder_resposta2xx_preservaStreaming() {
        WebClientConfig config = new WebClientConfig(new ExternalApiConfig());
        ExchangeFunction exchangeFunction = request -> Mono.just(
                ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", "application/json")
                        .body("[{\"id\":1,\"descricao\":\"A\"},{\"id\":2,\"descricao\":\"B\"}]")
                        .build()
        );

        WebClient client = config.webClientBuilder().exchangeFunction(exchangeFunction).build();
        List<CategoriaResponse> result = client.get().uri("http://localhost/test")
                .retrieve()
                .bodyToFlux(CategoriaResponse.class)
                .collectList()
                .block();

        assertEquals(2, result.size());
        assertEquals("A", result.get(0).descricao());
        assertEquals("B", result.get(1).descricao());
    }

    @Test
    @DisplayName("Deve preservar body de erro em respostas nao-2xx")
    void webClientBuilder_respostaErro_preservaBody() {
        WebClientConfig config = new WebClientConfig(new ExternalApiConfig());
        ExchangeFunction exchangeFunction = request -> Mono.just(
                ClientResponse.create(HttpStatus.BAD_GATEWAY)
                        .body("upstream-error")
                        .build()
        );

        WebClient client = config.webClientBuilder().exchangeFunction(exchangeFunction).build();
        WebClientResponseException ex = assertThrows(WebClientResponseException.class, () ->
                client.get().uri("http://localhost/test")
                        .retrieve()
                        .bodyToMono(String.class)
                        .block()
        );

        assertEquals(HttpStatus.BAD_GATEWAY, ex.getStatusCode());
        assertTrue(ex.getResponseBodyAsString().contains("upstream-error"));
    }
}
