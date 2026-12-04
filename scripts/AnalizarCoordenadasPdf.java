import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

public class AnalizarCoordenadasPdf {
    public static void main(String[] args) throws Exception {
        for (String pdfPath : args) {
            System.out.println("=== " + pdfPath + " ===");
            try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
                int pagina = 0;
                for (PDPage p : doc.getDocumentCatalog().getPages()) {
                    pagina++;
                    final Set<Float> ys = new TreeSet<>();
                    final Set<Float> xs = new TreeSet<>();
                    final int[] numTextos = {0};
                    PDFTextStripper stripper = new PDFTextStripper() {
                        @Override
                        protected void processTextPosition(TextPosition position) {
                            String t = position.getUnicode();
                            if (t != null && !t.trim().isEmpty()) {
                                float alto = p.getMediaBox().getHeight();
                                float y = alto - position.getY();
                                ys.add(Math.round(y * 10) / 10f);
                                xs.add(Math.round(position.getX() * 10) / 10f);
                                numTextos[0]++;
                            }
                        }
                    };
                    stripper.setStartPage(pagina);
                    stripper.setEndPage(pagina);
                    stripper.getText(doc);
                    System.out.printf("Pagina %d: textos=%d, Y distintos=%d, X distintos=%d%n",
                        pagina, numTextos[0], ys.size(), xs.size());
                    if (ys.size() <= 5) {
                        System.out.println("  Y valores: " + ys);
                    }
                }
            }
            System.out.println();
        }
    }
}
