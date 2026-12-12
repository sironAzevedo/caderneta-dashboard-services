package com.caderneta.service.impl;

import com.caderneta.model.FaturaCategoriaDetalheDTO;
import com.caderneta.model.FaturaDetalheDTO;
import com.caderneta.model.FaturaMesDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportExportServiceTest {

    private final ReportExportService exportService = new ReportExportService();

    private List<FaturaCategoriaDetalheDTO> sampleData() {
        var item = FaturaMesDTO.builder()
                .mes("Dezembro")
                .valor(new BigDecimal("580.00"))
                .build();
        var fatura = FaturaDetalheDTO.builder()
                .fatura("Condomínio")
                .valor(new BigDecimal("580.00"))
                .itens(List.of(item))
                .build();
        var cat = FaturaCategoriaDetalheDTO.builder()
                .categoria("Moradia")
                .valorTotal(new BigDecimal("580.00"))
                .faturas(List.of(fatura))
                .build();
        return List.of(cat);
    }

    @Test
    void shouldExportCsvWithUtf8BomAndItems() {
        byte[] bytes = exportService.exportCsv(sampleData());
        String csv = new String(bytes, StandardCharsets.UTF_8);

        assertTrue(csv.startsWith("\uFEFFCategoria;Descricao;Mes;Tipo;Valor"));
        assertTrue(csv.contains("Moradia;Condomínio;Dezembro;Despesa;580"));
    }

    @Test
    void shouldExportValidPdfBytes() {
        byte[] bytes = exportService.exportPdf(sampleData(), 2026, "Dezembro");
        String header = new String(bytes, 0, Math.min(bytes.length, 5), StandardCharsets.US_ASCII);

        assertTrue(bytes.length > 500);
        assertTrue(header.startsWith("%PDF-"));
    }
}
