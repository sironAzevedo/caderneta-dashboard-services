package com.caderneta.repository.impl;

import com.caderneta.clients.ReceitaClient;
import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ReceitaResumoAnualResponse;
import com.caderneta.repository.IReceitaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
@RequiredArgsConstructor
public class ReceitaRepositoryImpl implements IReceitaRepository {

    private final ReceitaClient receitaClient;

    @Override
    public Mono<ReceitaResumoAnualResponse> getResumoAnual(String email, int ano, HeaderInfoDTO headerInfo) {
        return receitaClient.getResumoAnual(email, ano, headerInfo);
    }
}
