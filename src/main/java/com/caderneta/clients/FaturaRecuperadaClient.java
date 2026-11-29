package com.caderneta.clients;

import com.caderneta.config.ExternalApiConfig;
import com.caderneta.model.ExternalEvolucaoMensalResponse;
import com.caderneta.model.ExternalGastosCategoriaResponse;
import com.caderneta.model.FaturaCategoriaDetalheDTO;
import com.caderneta.model.FaturasPorAnoResponse;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ProximasFaturasResponse;
import com.caderneta.model.ResumoPorCategoriaDTO;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.ReactiveCircuitBreakerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

@Slf4j
@Component
public class FaturaRecuperadaClient {
    private static final String KEY = "fatura-recuperada";

    private final WebClient webClient;
    private final ExternalApiConfig.ProductConfig.retryConfig retry;
    private final ReactiveCircuitBreaker circuitBreaker;

    public FaturaRecuperadaClient(@Qualifier("integrationClients") Map<String, WebClient> integrationClients,
                                  ExternalApiConfig config,
                                  ReactiveCircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.webClient = integrationClients.get(KEY);
        this.retry = config.getApi().get(KEY).getRetry();
        this.circuitBreaker = circuitBreakerFactory != null ? circuitBreakerFactory.create(KEY) : null;
    }

    public Mono<List<ExternalGastosCategoriaResponse>> getGastosPorCategoria(String email, int ano, HeaderInfoDTO headerInfo) {
        log.info("Buscando gastos por categoria para usuario: {}, ano: {}", email, ano);
        Mono<List<ExternalGastosCategoriaResponse>> call = webClient.get()
                .uri("/{email}/metrics/{ano}/balance-invoice", email, ano)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(ExternalGastosCategoriaResponse.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar gastos por categoria. email={}, ano={}. Error: {}", email, ano, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Mono<List<ExternalEvolucaoMensalResponse>> getEvolucaoMensal(String email, int ano, HeaderInfoDTO headerInfo) {
        log.info("Buscando evolução mensal para usuario: {}, ano: {}", email, ano);
        Mono<List<ExternalEvolucaoMensalResponse>> call = webClient.get()
                .uri("/{email}/ano?ano={ano}", email, ano)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(ExternalEvolucaoMensalResponse.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar evolução mensal. usuario={}, ano={}. Error: {}", email, ano, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Mono<ProximasFaturasResponse> getFaturasPorMes(String email, int mes, int ano, HeaderInfoDTO headerInfo, String pagamentoRealizado) {
        log.info("Buscando faturas para usuario: {}, mes: {}, ano: {}", email, mes, ano);

        var uri = "/{email}/mes&ano?mes={mes}&ano={ano}";
        Object[] params = {email, mes, ano};

        if (StringUtils.isNotBlank(pagamentoRealizado)) {
            uri = uri.concat("&pagamentoRealizado={pagamentoRealizado}");
            params = ArrayUtils.add(params, pagamentoRealizado);
        }

        Mono<ProximasFaturasResponse> call = webClient.get()
                .uri(uri, params)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToMono(ProximasFaturasResponse.class)
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar faturas por mês. usuario={}, mes={}, ano={}. Error: {}", email, mes, ano, e.getMessage());
            // Nunca retornar Mono.empty(): Mono.zip em DashboardServiceImpl descartaria todas as demais chamadas
            return Mono.just(new ProximasFaturasResponse("0,00", "0,00", List.of()));
        });
    }

    public Mono<List<Integer>> getAnosFaturasRecuperadas(String email, HeaderInfoDTO headerInfo) {
        log.info("Buscando lista de anos de faturas recuperadas para usuario: {}", email);
        Mono<List<Integer>> call = webClient.get()
                .uri("/{email}/years", email)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(Integer.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar lista de anos de faturas recuperadas. usuario={}. Error: {}", email, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Mono<List<FaturasPorAnoResponse>> getFaturasPorAno(String email, Integer ano, HeaderInfoDTO headerInfo) {
        log.info("Buscando faturas para usuario: {}, ano: {}", email, ano);
        Mono<List<FaturasPorAnoResponse>> call = webClient.get()
                .uri("/{email}/ano?ano={ano}", email, ano)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(FaturasPorAnoResponse.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar faturas por ano. usuario={}, ano={}. Error: {}", email, ano, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Mono<List<ResumoPorCategoriaDTO>> getResumoPorCategoria(String email, int ano, HeaderInfoDTO headerInfo) {
        log.info("Buscando resumo por categoria para usuario: {}, ano: {}", email, ano);
        Mono<List<ResumoPorCategoriaDTO>> call = webClient.get()
                .uri("/{email}/summary/{ano}", email, ano)
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(ResumoPorCategoriaDTO.class)
                .collectList()
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        return runWithCircuitBreaker(call, e -> {
            log.error("Erro ao buscar resumo por categoria. email={}, ano={}. Error: {}", email, ano, e.getMessage());
            return Mono.just(List.of());
        });
    }

    public Flux<FaturaCategoriaDetalheDTO> getReport(String email, String categoria, int ano, Integer mes, HeaderInfoDTO headerInfo) {
        log.info("Buscando detalhe por categoria. email={}, ano={}", email, ano);

        Flux<FaturaCategoriaDetalheDTO> call = webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{email}/detalhe/{ano}")
                        .queryParamIfPresent("categoria", Optional.ofNullable(categoria))
                        .queryParamIfPresent("mes", Optional.ofNullable(mes))
                        .build(email, ano))
                .headers(h -> {
                    h.add("transactionid", headerInfo.transactionId());
                    h.add("Authorization", headerInfo.token());
                })
                .retrieve()
                .bodyToFlux(FaturaCategoriaDetalheDTO.class)
                .retryWhen(ClientResilienceSupport.retrySpec(retry));

        Function<Throwable, Flux<FaturaCategoriaDetalheDTO>> fallback = e -> {
            log.error("Erro ao buscar detalhe por categoria. email={}, ano={}", email, ano, e);
            return Flux.empty();
        };

        if (circuitBreaker != null) {
            return circuitBreaker.run(call, fallback);
        }
        return call.onErrorResume(fallback);
    }

    private <T> Mono<T> runWithCircuitBreaker(Mono<T> call, Function<Throwable, Mono<T>> fallback) {
        if (circuitBreaker != null) {
            return circuitBreaker.run(call, fallback);
        }
        return call.onErrorResume(fallback);
    }
}
