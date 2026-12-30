package com.caderneta.model;

import java.math.BigDecimal;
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
        String codigoBarras,
        LocalDate dataPagamento,
        BigDecimal multaPercentual,
        BigDecimal jurosMensalPercentual,
        String valorMulta,
        String valorJuros,
        String valorAtualizado,
        String valorPago,
        Long diasAtraso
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
        this(codigo, nome, valor, dataVencimento, pagamentoRealizado, linkDoc, linkDocUpload,
                categoria, icon, null, null, null, null, null, null, null, null, null, null);
    }

    public FaturaResponse(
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
        this(codigo, nome, valor, dataVencimento, pagamentoRealizado, linkDoc, linkDocUpload,
                categoria, icon, resumoGastos, codigoBarras, null, null, null, null, null, null, null, null);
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
                this.codigoBarras,
                this.dataPagamento,
                this.multaPercentual,
                this.jurosMensalPercentual,
                this.valorMulta,
                this.valorJuros,
                this.valorAtualizado,
                this.valorPago,
                this.diasAtraso
        );
    }
}
