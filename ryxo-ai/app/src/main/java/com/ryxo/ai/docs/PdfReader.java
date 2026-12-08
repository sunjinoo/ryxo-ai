package com.ryxo.ai.docs;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/** PDF text through PDFBox. Page markers are kept so a citation can name the page. */
public final class PdfReader implements DocumentReader {

    @Override public String name() { return "pdf"; }

    @Override
    public boolean supports(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    @Override
    public String read(Path file) throws IOException {
        try (PDDocument doc = PDDocument.load(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            StringBuilder out = new StringBuilder();
            int pages = doc.getNumberOfPages();
            for (int p = 1; p <= pages; p++) {
                stripper.setStartPage(p);
                stripper.setEndPage(p);
                out.append("\n[[page ").append(p).append("]]\n").append(stripper.getText(doc));
            }
            return out.toString();
        }
    }
}
