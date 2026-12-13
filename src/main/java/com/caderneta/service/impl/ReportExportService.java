package com.caderneta.service.impl;

import com.caderneta.model.FaturaCategoriaDetalheDTO;
import com.caderneta.model.FaturaDetalheDTO;
import com.caderneta.model.FaturaMesDTO;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Service
public class ReportExportService {

    private static final Locale PT_BR = Locale.of("pt", "BR");
    private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public byte[] exportCsv(List<FaturaCategoriaDetalheDTO> categories) {
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF'); // UTF-8 BOM para Excel
        sb.append("Categoria;Descricao;Mes;Tipo;Valor\n");

        if (categories != null) {
            for (FaturaCategoriaDetalheDTO cat : categories) {
                String catName = safe(cat.getCategoria());
                if (cat.getFaturas() == null || cat.getFaturas().isEmpty()) {
                    sb.append(escapeCsv(catName)).append(";;;-;").append(formatDecimal(cat.getValorTotal())).append('\n');
                    continue;
                }
                for (FaturaDetalheDTO fatura : cat.getFaturas()) {
                    String faturaName = safe(fatura.getFatura());
                    if (fatura.getItens() == null || fatura.getItens().isEmpty()) {
                        sb.append(escapeCsv(catName)).append(';')
                                .append(escapeCsv(faturaName)).append(';')
                                .append("-;Despesa;")
                                .append(formatDecimal(fatura.getValor())).append('\n');
                        continue;
                    }
                    for (FaturaMesDTO item : fatura.getItens()) {
                        sb.append(escapeCsv(catName)).append(';')
                                .append(escapeCsv(faturaName)).append(';')
                                .append(escapeCsv(safe(item.getMes()))).append(';')
                                .append("Despesa;")
                                .append(formatDecimal(item.getValor())).append('\n');
                    }
                }
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] exportPdf(List<FaturaCategoriaDetalheDTO> categories, Integer ano, String mes) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 36, 36, 40, 36);
        PdfWriter.getInstance(document, baos);
        document.open();

        Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, Color.DARK_GRAY);
        Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.GRAY);
        Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.WHITE);
        Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
        Font totalFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, Color.BLACK);

        document.add(new Paragraph("Relatório Financeiro — Vida de Finanças", titleFont));
        String periodo = StringUtils.isNotBlank(mes) ? String.format("Período: %s / %s", mes, ano) : String.format("Ano: %s", ano);
        document.add(new Paragraph(periodo + "   •   Gerado em: " + LocalDateTime.now().format(DATE_TIME_FMT), subFont));
        document.add(new Paragraph(" "));

        BigDecimal totalGeral = BigDecimal.ZERO;
        PdfPTable table = new PdfPTable(new float[]{2.5f, 3f, 2f, 2f});
        table.setWidthPercentage(100);

        for (String col : new String[]{"Categoria", "Descrição", "Mês", "Valor"}) {
            PdfPCell cell = new PdfPCell(new Phrase(col, headerFont));
            cell.setBackgroundColor(new Color(37, 99, 235));
            cell.setPadding(6);
            table.addCell(cell);
        }

        if (categories != null) {
            for (FaturaCategoriaDetalheDTO cat : categories) {
                totalGeral = totalGeral.add(cat.getValorTotal() != null ? cat.getValorTotal() : BigDecimal.ZERO);
                String catName = safe(cat.getCategoria());
                if (cat.getFaturas() == null || cat.getFaturas().isEmpty()) {
                    addRow(table, cellFont, catName, "-", "-", formatBrl(cat.getValorTotal()));
                    continue;
                }
                for (FaturaDetalheDTO fatura : cat.getFaturas()) {
                    String faturaName = safe(fatura.getFatura());
                    if (fatura.getItens() == null || fatura.getItens().isEmpty()) {
                        addRow(table, cellFont, catName, faturaName, "-", formatBrl(fatura.getValor()));
                        continue;
                    }
                    for (FaturaMesDTO item : fatura.getItens()) {
                        addRow(table, cellFont, catName, faturaName, safe(item.getMes()), formatBrl(item.getValor()));
                    }
                }
            }
        }

        document.add(table);
        document.add(new Paragraph(" "));
        Paragraph totalParagraph = new Paragraph("Total Geral: " + formatBrl(totalGeral), totalFont);
        totalParagraph.setAlignment(Element.ALIGN_RIGHT);
        document.add(totalParagraph);

        document.close();
        return baos.toByteArray();
    }

    private void addRow(PdfPTable table, Font font, String c1, String c2, String c3, String c4) {
        for (String val : new String[]{c1, c2, c3, c4}) {
            PdfPCell cell = new PdfPCell(new Phrase(val, font));
            cell.setPadding(5);
            table.addCell(cell);
        }
    }

    private String safe(String val) {
        return val != null ? val : "";
    }

    private String escapeCsv(String val) {
        if (val.contains(";") || val.contains("\"") || val.contains("\n")) {
            return "\"" + val.replace("\"", "\"\"") + "\"";
        }
        return val;
    }

    private String formatDecimal(BigDecimal value) {
        BigDecimal v = value != null ? value : BigDecimal.ZERO;
        return NumberFormat.getNumberInstance(PT_BR).format(v);
    }

    private String formatBrl(BigDecimal value) {
        BigDecimal v = value != null ? value : BigDecimal.ZERO;
        return NumberFormat.getCurrencyInstance(PT_BR).format(v);
    }
}
