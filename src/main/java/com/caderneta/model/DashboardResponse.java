package com.caderneta.model;

import com.caderneta.model.enums.ReceitaStatus;

import java.util.List;

public record DashboardResponse(
        SetupBeginResponse setupBegin,
        Boolean hasData,
        String messageNotData,
        List<StatsResponse> statsResponses,
        List<GastosCategoriaResponse> gastosPorCategoria,
        List<EvolucaoMensalResponse> evolucaoMensal,
        List<FaturaResponse> faturasMes,
        ReceitaStatus receitaStatus
) {
    public DashboardResponse(
            SetupBeginResponse setupBegin,
            Boolean hasData,
            String messageNotData,
            List<StatsResponse> statsResponses,
            List<GastosCategoriaResponse> gastosPorCategoria,
            List<EvolucaoMensalResponse> evolucaoMensal,
            List<FaturaResponse> faturasMes
    ) {
        this(setupBegin, hasData, messageNotData, statsResponses, gastosPorCategoria, evolucaoMensal, faturasMes, ReceitaStatus.DISPONIVEL);
    }
}
