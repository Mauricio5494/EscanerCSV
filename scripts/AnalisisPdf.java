import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

/**
 * Analiza el PDF real: imprime los primeros N fragmentos de texto con coordenadas
 * para entender la fragmentación letra-por-letra.
 */
public class AnalisisPdf {
    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";
        int max = args.length > 0 ? Integer.parseInt(args[0]) : 80;

        List<float[]> resultados = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDPage pagina = doc.getPage(i);
                float altoPagina = (float) pagina.getMediaBox().getHeight();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition position) {
                        String texto = position.getUnicode();
                        if (texto != null && !texto.trim().isEmpty()) {
                            resultados.add(new float[]{
                                (float) position.getX(),
                                altoPagina - (float) position.getY(),
                                (float) position.getWidth(),
                                (float) position.getHeight(),
                                resultados.size() // índice como marcador
                            });
                            System.out.printf(
                                "idx=%-4d texto=%-8s x=%8.2f y=%8.2f w=%6.2f h=%6.2f  centroX=%8.2f%n",
                                resultados.size()-1, texto,
                                (float) position.getX(), altoPagina - (float) position.getY(),
                                (float) position.getWidth(), (float) position.getHeight(),
                                (float) position.getX() + (float) position.getWidth()/2f
                            );
                            if (resultados.size() >= max) {
                                throw new RuntimeException("STOP");
                            }
                        }
                    }
                };
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                try { stripper.getText(doc); } catch (RuntimeException e) { if (!"STOP".equals(e.getMessage())) throw e; break; }
            }
            if (resultados.size() >= max) return;
        }
        System.out.println("\nTotal fragmentos en página: " + resultados.size());
    }
}
