package com.caderneta.model;

import java.time.LocalDate;

public record FaturaResponse(
        String codigo,
        String nome,
        String valor,
        LocalDate dataVencimento,
        String pagamentoRealizado,
        String linkDoc,
        String linkDocUpload,
        String categoria,
        String icon,
        String resumoGastos,
        String codigoBarras
) {
    public FaturaResponse(
            String codigo,
            String nome,
            String valor,
            LocalDate dataVencimento,
            String pagamentoRealizado,
            String linkDoc,
            String linkDocUpload,
            String categoria,
            String icon
    ) {
        this(codigo, nome, valor, dataVencimento, pagamentoRealizado, linkDoc, linkDocUpload, categoria, icon, null, null);
    }

    public FaturaResponse withIcon(String icon) {
        return new FaturaResponse(
                this.codigo,
                this.nome,
                this.valor,
                this.dataVencimento,
                this.pagamentoRealizado,
                this.linkDoc,
                this.linkDocUpload,
                this.categoria,
                icon,
                this.resumoGastos,
                this.codigoBarras
        );
    }
}
