package com.caderneta.model;

import com.caderneta.model.enums.ReceitaStatus;

public record ReceitaResumoResult(
        ReceitaStatus status,
        ReceitaResumoAnualResponse resumo
) {
    public boolean isDisponivel() {
        return status == ReceitaStatus.DISPONIVEL && resumo != null;
    }

    public static ReceitaResumoResult disponivel(ReceitaResumoAnualResponse resumo, int ano) {
        return new ReceitaResumoResult(
                ReceitaStatus.DISPONIVEL,
                resumo != null ? resumo : ReceitaResumoAnualResponse.empty(ano)
        );
    }

    public static ReceitaResumoResult indisponivel() {
        return new ReceitaResumoResult(ReceitaStatus.INDISPONIVEL, null);
    }
}
