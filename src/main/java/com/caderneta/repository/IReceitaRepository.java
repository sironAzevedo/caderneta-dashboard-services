package com.caderneta.repository;

import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ReceitaResumoAnualResponse;
import reactor.core.publisher.Mono;

public interface IReceitaRepository {
    Mono<ReceitaResumoAnualResponse> getResumoAnual(String email, int ano, HeaderInfoDTO headerInfo);
}
