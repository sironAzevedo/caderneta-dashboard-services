package com.caderneta.repository;

import com.caderneta.model.HeaderInfoDTO;
import com.caderneta.model.ReceitaResumoResult;
import reactor.core.publisher.Mono;

public interface IReceitaRepository {
    Mono<ReceitaResumoResult> getResumoAnual(String email, int ano, HeaderInfoDTO headerInfo);
}
