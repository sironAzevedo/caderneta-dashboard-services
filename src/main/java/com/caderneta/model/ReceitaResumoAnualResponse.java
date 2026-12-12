package com.caderneta.model;

import java.math.BigDecimal;
import java.util.List;

public record ReceitaResumoAnualResponse(
        Integer ano,
        BigDecimal totalRecebido,
        BigDecimal totalPrevisto,
        BigDecimal totalGeral,
        BigDecimal mediaMensal,
        BigDecimal percentualFixa,
        BigDecimal percentualVariavel,
        List<MesResumoResponse> meses
) {
    public record MesResumoResponse(
            Integer mes,
            BigDecimal totalRecebido,
            BigDecimal totalPrevisto,
            Long quantidade
    ) {
        public BigDecimal totalMes() {
            BigDecimal rec = totalRecebido != null ? totalRecebido : BigDecimal.ZERO;
            BigDecimal prev = totalPrevisto != null ? totalPrevisto : BigDecimal.ZERO;
            return rec.add(prev);
        }
    }

    public static ReceitaResumoAnualResponse empty(int ano) {
        return new ReceitaResumoAnualResponse(
                ano,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of()
        );
    }
}
