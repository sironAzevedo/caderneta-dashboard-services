package com.caderneta.config;

import io.netty.channel.ChannelOption;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Configuration
@RequiredArgsConstructor
public class WebClientConfig {

    private static final int MAX_IN_MEMORY_SIZE_BYTES = 2 * 1024 * 1024; // 2 MB

    private final ExternalApiConfig externalApiConfig;

    @Bean
    public WebClient.Builder webClientBuilder() {
        ExchangeStrategies strategies = ExchangeStrategies.builder()
                .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_SIZE_BYTES))
                .build();

        return WebClient.builder()
                .exchangeStrategies(strategies)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .filter(logRequest())
                .filter(logResponse());
    }

    @Bean
    @Qualifier("integrationClients")
    public Map<String, WebClient> integrationClients(WebClient.Builder webClientBuilder) {
        return externalApiConfig.getApi().entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            var apiConfig = entry.getValue();
                            return webClientBuilder
                                    .clone()
                                    .clientConnector(
                                            new ReactorClientHttpConnector(
                                                    createHttpClient(
                                                            entry.getKey(),
                                                            apiConfig.getRequestTimeout(),
                                                            apiConfig.getConnectionTimeout()
                                                    )
                                            )
                                    )
                                    .baseUrl(apiConfig.getBaseUrl())
                                    .build();
                        }
                ));
    }

    private static HttpClient createHttpClient(String poolName, Integer requestTimeout, Integer connectionTimeout) {
        ConnectionProvider provider = ConnectionProvider.builder("webclient-" + poolName)
                .maxConnections(30)
                .pendingAcquireMaxCount(60)
                .pendingAcquireTimeout(Duration.ofSeconds(10))
                .maxIdleTime(Duration.ofSeconds(30))
                .maxLifeTime(Duration.ofMinutes(5))
                .evictInBackground(Duration.ofSeconds(30))
                .build();

        return HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectionTimeout)
                .option(ChannelOption.SO_KEEPALIVE, true)
                .responseTimeout(Duration.ofMillis(requestTimeout))
                .compress(true);
    }

    private ExchangeFilterFunction logRequest() {
        return ExchangeFilterFunction.ofRequestProcessor(clientRequest -> {
            log.info("Realizando chamada para o produto: {} {}", clientRequest.method(), clientRequest.url());
            return Mono.just(clientRequest);
        });
    }

    private ExchangeFilterFunction logResponse() {
        return ExchangeFilterFunction.ofResponseProcessor(clientResponse -> {
            log.info("O produto [{}] retornou status: [{}]", clientResponse.request().getURI(), clientResponse.statusCode());
            if (clientResponse.statusCode().is2xxSuccessful()) {
                return Mono.just(clientResponse);
            }

            return clientResponse.bodyToMono(String.class)
                    .defaultIfEmpty("")
                    .map(body -> {
                        log.warn("Body da resposta de erro [{}]: {}", clientResponse.statusCode(), body);
                        return clientResponse.mutate().body(body).build();
                    });
        });
    }
}
